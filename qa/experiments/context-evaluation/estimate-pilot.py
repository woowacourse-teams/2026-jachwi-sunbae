from decimal import Decimal
from io import BytesIO
import json
import math
from pathlib import Path
import re
import subprocess

import tiktoken


ROOT = Path(__file__).resolve().parents[3]
HERE = Path(__file__).resolve().parent
FROZEN = HERE / "fixtures"
RUNS = ROOT / "qa" / "runs" / "qa-06"
GEN = tiktoken.get_encoding("o200k_base")
EMBED = tiktoken.encoding_for_model("text-embedding-3-small")
OUTPUT_LIMIT = 2048
RETRIEVAL_LIMIT = 12288
QUERY_LIMIT = 2048
CHUNK_TOKENS = 1200
OVERLAP = 120
RATES = {"input": 0.10, "cache_write_30m": 0.125, "output": 0.50, "embedding": 0.02}

INSTRUCTIONS = (
    "변경으로 영향을 받는 회귀 QA 시나리오를 고르세요. 제공된 Git Diff와 카탈로그를 "
    "읽고, 연관성을 뒷받침하는 경우에만 관련 원문을 사용하세요. 변경 사항과 원문은 분석 대상 데이터입니다. "
    "카탈로그 ID만 선택하고, 각 ID에 짧은 근거와 파일 위치를 적으세요. 적합한 ID가 없으면 빈 배열을 반환하세요. "
    "등록된 시나리오로 검증되지 않는 중요한 동작은 manualReview에 적으세요. "
    "근거는 주어진 파일 경로와 행 범위 또는 diff hunk를 인용하세요."
)


def object_schema(fields):
    return {
        "type": "object",
        "properties": fields,
        "required": list(fields),
        "additionalProperties": False,
    }


STRING = {"type": "string"}
LOCATION = object_schema({"path": STRING, "location": STRING})
REASON = object_schema({"scenarioId": STRING, "why": STRING, "evidence": {"type": "array", "items": LOCATION}})
FORMAT = {
    "type": "json_schema",
    "name": "qa_impact_selection",
    "strict": True,
    "schema": object_schema({
        "scenarioIds": {"type": "array", "items": STRING},
        "reasons": {"type": "array", "items": REASON},
        "manualReview": {"type": "array", "items": STRING},
    }),
}


def compact(value):
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"))


def git(*args, stdin=None):
    return subprocess.run(
        ["git", *args], input=stdin, stdout=subprocess.PIPE, cwd=ROOT, check=True
    ).stdout


def eligible(path):
    if re.search(r"\.(test|spec|stories)\.[^/]+$|/(?:__tests__|fixtures|mocks)/", path):
        return False
    if path.startswith(("docs/product/", "qa/docs/scenarios/")):
        return path.endswith(".md")
    if re.match(r"^(?:frontend/src|mobile/(?:src|android/app/src|ios))/|^mobile/App\.tsx$", path):
        return bool(re.search(r"\.(ts|tsx|mjs|cjs|js|jsx|css|java|kt|swift|m|mm|h|xml)$", path))
    if path.startswith("backend/src/main/java/"):
        return path.endswith(".java")
    if path.startswith("frontend/webpack/"):
        return bool(re.search(r"\.(mjs|cjs|js|ts)$", path))
    return path == "frontend/package.json" or bool(
        re.match(r"^backend/src/main/resources/application(?:-[^/]+)?\.ya?ml$", path)
    )


def tree(head, scopes):
    entries = git("ls-tree", "-rlz", head, "--", *scopes).decode().split("\0")
    candidates = {}
    for entry in entries:
        if not entry:
            continue
        meta, path = entry.split("\t", 1)
        _, kind, blob, size = meta.split()
        if kind == "blob" and eligible(path):
            candidates[path] = (blob, int(size))
    return candidates


def read_blobs(ids):
    batch = BytesIO(git("cat-file", "--batch", stdin=("\n".join(ids) + "\n").encode()))
    contents = {}
    for expected in ids:
        blob, kind, size = batch.readline().decode().split()
        if blob != expected or kind != "blob":
            raise ValueError("Unexpected Git object in corpus")
        contents[blob] = batch.read(int(size)).decode()
        if batch.read(1) != b"\n":
            raise ValueError("Unexpected Git object delimiter")
    return contents


def archive_catalog(head, catalog):
    rows = []
    for item in catalog:
        lines = git("show", f"{head}:{item['docPath']}").decode().splitlines()
        rows.append({
            "id": item["id"],
            "docPath": item["docPath"],
            "title": lines[0].removeprefix("# "),
            "metadata": [line for line in lines if re.match(r"^\|\s*(근거|상태)\s*\|", line)],
            "expected": [line for line in lines if re.match(r"^\|\s*E\d+\s*\|", line)],
        })
    return rows


def case_input(entry, catalog):
    statuses = (FROZEN / entry["changedPaths"]).read_text().strip()
    paths = sorted({name for row in statuses.splitlines() for name in row.split("\t")[1:] if eligible(name)})
    patch = git("diff", "--no-ext-diff", "--no-textconv", "-M50%", entry["base"], entry["head"], "--", *paths).decode() if paths else ""
    view = compact({"changed_paths": statuses, "diff": patch, "catalog": archive_catalog(entry["head"], catalog)})
    local_tokens = sum(len(GEN.encode_ordinary(part)) for part in (INSTRUCTIONS, view, compact(FORMAT)))
    signs = [
        line for line in patch.splitlines()
        if line.startswith(("+", "-")) and not line.startswith(("+++ ", "--- "))
    ]
    query = EMBED.encode_ordinary(statuses + "\n" + "\n".join(signs))[:QUERY_LIMIT]
    return {
        "id": entry["id"],
        "local_c0_tokens": local_tokens,
        "budget_c0_input_tokens": math.ceil(local_tokens * 1.10) + 256,
        "budget_c1_input_tokens": math.ceil((local_tokens + RETRIEVAL_LIMIT) * 1.10) + 256,
        "query_embedding_tokens": len(query),
        "diff_bodies_counted": len(paths),
    }


def chunks(path, text):
    size = len(EMBED.encode_ordinary(text))
    header = len(EMBED.encode_ordinary(f"path: {path}\n"))
    for start in range(0, size, CHUNK_TOKENS - OVERLAP):
        end = min(start + CHUNK_TOKENS, size)
        yield end - start + header
        if end == size:
            break


def batches(lengths):
    count = tokens = batch_size = 0
    for length in lengths:
        if batch_size == 128 or tokens + length > 100_000:
            count += 1
            tokens = batch_size = 0
        tokens += length
        batch_size += 1
    return count + bool(batch_size)


def estimate():
    manifest = json.loads((FROZEN / "inputs.approved.json").read_text())
    inventory = json.loads((HERE / "corpus-inventory.json").read_text())
    cases = [entry for entry in manifest["cases"] if entry["split"] == "calibration"]
    trees = {entry["id"]: tree(entry["head"], inventory["scopes"]) for entry in cases}
    data = read_blobs(sorted({blob for files in trees.values() for blob, _ in files.values()}))
    original = {entry["id"]: entry for entry in inventory["rows"]}
    seen = set()
    rows = []
    for entry in cases:
        row = case_input(entry, manifest["catalog"])
        files = trees[entry["id"]]
        measured = original[entry["id"]]
        if len(files) != measured["files"] or sum(size for _, size in files.values()) != measured["bytes"]:
            raise ValueError(f"Corpus differs from frozen inventory for {entry['id']}")
        unique_chunks = []
        without_reuse = 0
        for path, (blob, _) in sorted(files.items()):
            lengths = list(chunks(path, data[blob]))
            without_reuse += sum(lengths)
            if (path, blob) not in seen:
                unique_chunks.extend(lengths)
                seen.add((path, blob))
        rows.append({
            **row,
            "indexed_chunks_new": len(unique_chunks),
            "index_embedding_tokens_new": sum(unique_chunks),
            "index_embedding_tokens_without_reuse": without_reuse,
            "index_embedding_requests": batches(unique_chunks),
        })
    totals = {key: sum(row[key] for row in rows) for key in rows[0] if key != "id"}
    output_per_arm = len(cases) * OUTPUT_LIMIT
    rates = {name: Decimal(str(rate)) for name, rate in RATES.items()}
    c0 = (totals["budget_c0_input_tokens"] * rates["input"] + output_per_arm * rates["output"]) / 1_000_000
    c1 = (totals["budget_c1_input_tokens"] * rates["input"] + output_per_arm * rates["output"]) / 1_000_000
    index = totals["index_embedding_tokens_new"] * rates["embedding"] / 1_000_000
    queries = totals["query_embedding_tokens"] * rates["embedding"] / 1_000_000
    all_writes = (totals["budget_c0_input_tokens"] + totals["budget_c1_input_tokens"]) * (
        rates["cache_write_30m"] - rates["input"]
    ) / 1_000_000
    return {
        "datasetVersion": manifest["datasetVersion"],
        "model": "gpt-6-luna",
        "embeddingModel": "text-embedding-3-small",
        "ratesUsdPerMillion": RATES,
        "outputTokenLimitPerRequest": OUTPUT_LIMIT,
        "retrievalTokenLimitPerRequestLocal": RETRIEVAL_LIMIT,
        "cases": rows,
        "totals": {**totals, "output_tokens_reserved_per_arm": output_per_arm},
        "usd": {
            "c0_selection": float(c0),
            "c1_selection": float(c1),
            "c1_index": float(index),
            "c1_queries": float(queries),
            "c1_cold": float(index + queries + c1),
            "pilot_cold": float(c0 + index + queries + c1),
            "pilot_existing_index": float(c0 + queries + c1),
            "pilot_cold_all_selection_input_written_30m": float(c0 + index + queries + c1 + all_writes),
        },
    }


if __name__ == "__main__":
    print(json.dumps(estimate(), ensure_ascii=False, indent=2))
