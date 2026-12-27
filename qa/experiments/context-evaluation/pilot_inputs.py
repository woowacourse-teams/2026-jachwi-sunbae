from dataclasses import dataclass
import json
from pathlib import Path
import re
from runpy import run_path

HERE = Path(__file__).resolve().parent
PLAN = run_path(str(HERE / "estimate-pilot.py"))
ROOT, FROZEN = PLAN["ROOT"], PLAN["FROZEN"]
GEN, EMBED = PLAN["GEN"], PLAN["EMBED"]
git, compact, eligible = PLAN["git"], PLAN["compact"], PLAN["eligible"]

SENSITIVE = re.compile(
    r"-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----"
    r"|(?<![A-Za-z0-9_])(?:sk-(?:proj-)?[A-Za-z0-9_-]{22,}|gh[pousr]_[A-Za-z0-9]{30,}"
    r"|github_pat_[A-Za-z0-9_]{25,}|(?:AKIA|ASIA)[A-Z0-9]{16}|AIza[A-Za-z0-9_-]{30,}"
    r"|xox[baprs]-[A-Za-z0-9-]{14,}|phc_[A-Za-z0-9]{20,})"
    r"|(?i:\b(?:api[_-]?key|password|secret|access[_-]?token|client[_-]?secret)\s*[:=]\s*[\"'][A-Za-z0-9+/=_.-]{16,}[\"'])"
    r"|\b[\w.+-]+@[\w.-]+\.[a-zA-Z]{2,}\b"
    r"|\b01[016789][ -]?\d{3,4}[ -]?\d{4}\b"
    r"|https?://[^/\s:]+:[^/\s@]+@",
)


@dataclass(frozen=True)
class Chunk:
    key: tuple
    path: str
    first_line: int
    last_line: int
    text: str
    tokens: tuple


@dataclass(frozen=True)
class Case:
    id: str
    base: str
    head: str
    common: dict
    query: tuple
    chunks: tuple
    omitted: tuple
    estimated_c0_tokens: int


def slices(path, blob, source):
    body = EMBED.encode_ordinary(source)
    header = EMBED.encode_ordinary(f"path: {path}\n")
    width, overlap = PLAN["CHUNK_TOKENS"], PLAN["OVERLAP"]
    raw = source.encode()
    for offset in range(0, len(body), width - overlap):
        offset_end = min(offset + width, len(body))
        start = len(EMBED.decode_bytes(body[:offset]))
        end = start + len(EMBED.decode_bytes(body[offset:offset_end]))
        yield Chunk(
            (path, blob, offset), path,
            raw.count(b"\n", 0, start) + 1,
            raw.count(b"\n", 0, max(start, end - 1)) + 1,
            raw[start:end].decode(errors="replace"),
            tuple(header + body[offset:offset_end]),
        )
        if offset_end == len(body):
            break


def prepare(split="calibration"):
    manifest = json.loads((FROZEN / "inputs.approved.json").read_text())
    inventory = json.loads((HERE / "corpus-inventory.json").read_text())
    expected = {
        "calibration": ["C02", "C03", "C06", "C07"],
        "holdout": ["C01", "C04", "C05", "C08", "C09"],
    }
    entries = [row for row in manifest["cases"] if row["split"] == split]
    if manifest["datasetVersion"] != "0.1.0" or [row["id"] for row in entries] != expected[split]:
        raise ValueError("Unexpected dataset or split")
    trees = {
        sha: PLAN["tree"](sha, inventory["scopes"])
        for sha in dict.fromkeys(sha for row in entries for sha in (row["base"], row["head"]))
    }
    data = PLAN["read_blobs"](sorted({blob for tree in trees.values() for blob, _ in tree.values()}))
    blocked = {blob for blob, content in data.items() if SENSITIVE.search(content)}
    chunks_by_file = {}
    prepared = []
    for entry in entries:
        base, head = entry["base"], entry["head"]
        status = (FROZEN / entry["changedPaths"]).read_text().strip()
        paths = sorted({name for line in status.splitlines() for name in line.split("\t")[1:] if eligible(name)})
        safe_paths = [
            path for path in paths
            if not any(path in trees[sha] and trees[sha][path][0] in blocked for sha in (base, head))
        ]
        patch = ""
        if safe_paths:
            patch = git("diff", "--no-ext-diff", "--no-textconv", "-M50%", base, head, "--", *safe_paths).decode()
        catalog = PLAN["archive_catalog"](head, manifest["catalog"])
        common = {"changed_paths": status, "diff": patch, "catalog": catalog}
        if SENSITIVE.search(compact(common)):
            raise ValueError(f"{entry['id']} shared input requires manual review")
        signed = [
            line for line in patch.splitlines()
            if line.startswith(("+", "-")) and not line.startswith(("+++ ", "--- "))
        ]
        query = tuple(EMBED.encode_ordinary(status + "\n" + "\n".join(signed))[:PLAN["QUERY_LIMIT"]])
        files = trees[head]
        chunks = []
        skipped = set(paths) - set(safe_paths)
        for path, (blob, _) in sorted(files.items()):
            if blob in blocked:
                skipped.add(path)
                continue
            if (path, blob) not in chunks_by_file:
                chunks_by_file[path, blob] = tuple(slices(path, blob, data[blob]))
            chunks.extend(chunks_by_file[path, blob])
        c0_tokens = sum(
            len(GEN.encode_ordinary(part)) for part in (PLAN["INSTRUCTIONS"], compact(common), compact(PLAN["FORMAT"]))
        )
        prepared.append(Case(
            entry["id"], base, head, common, query, tuple(chunks), tuple(sorted(skipped)), c0_tokens
        ))
    return manifest["datasetVersion"], prepared


def batches(chunks):
    batch = []
    size = 0
    for chunk in chunks:
        if batch and (len(batch) == 128 or size + len(chunk.tokens) > 100_000):
            yield batch
            batch, size = [], 0
        batch.append(chunk)
        size += len(chunk.tokens)
    if batch:
        yield batch


def select_context(case, query_vector, vectors):
    ranked = sorted(
        case.chunks,
        key=lambda chunk: sum(a * b for a, b in zip(query_vector, vectors[chunk.key])),
        reverse=True,
    )
    selected = []
    by_path = {}
    for chunk in ranked:
        if by_path.get(chunk.path, 0) >= 2:
            continue
        item = {"path": chunk.path, "lines": f"{chunk.first_line}-{chunk.last_line}", "text": chunk.text}
        trial = selected + [item]
        if len(GEN.encode_ordinary(compact(trial))) > PLAN["RETRIEVAL_LIMIT"]:
            continue
        selected = trial
        by_path[chunk.path] = by_path.get(chunk.path, 0) + 1
        if len(selected) == 8:
            break
    return selected
