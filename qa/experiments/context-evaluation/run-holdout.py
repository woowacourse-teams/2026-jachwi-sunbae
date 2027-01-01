from argparse import ArgumentParser
from datetime import datetime, timezone
from itertools import islice
import json
import re
from runpy import run_path
from time import monotonic
from urllib.error import HTTPError, URLError
from urllib.request import Request
from uuid import uuid4

from pilot_inputs import HERE, PLAN, SENSITIVE, batches, compact, prepare, select_context
from pilot_scores import proposal

BASE = run_path(str(HERE / "run-pilot.py"))
ESTIMATE = run_path(str(HERE / "estimate-holdout.py"))
Transport, RunError = BASE["Transport"], BASE["PilotError"]
json_file = BASE["json_file"]
BUDGET = 1_000_000_000
SELECTORS = ("B", "C0", "C1")
REPEATS = ESTIMATE["REPEATS"]


def response_body(instruction, content, schema, limit, cache_key=None):
    user_content = compact(content) if isinstance(content, dict) else content
    payload = {
        "model": BASE["GEN_MODEL"], "service_tier": "default", "store": False, "truncation": "disabled",
        "input": [{"role": "developer", "content": instruction}, {"role": "user", "content": user_content}],
        "text": {"format": schema}, "reasoning": {"effort": "low"}, "max_output_tokens": limit,
        "prompt_cache_options": {"mode": "explicit", "ttl": "30m"},
    }
    if cache_key:
        payload["prompt_cache_key"] = cache_key
    return payload


class HoldoutTransport(Transport):
    def __init__(self, key, out_dir, request_limit):
        super().__init__(key, out_dir, BUDGET, request_limit)
        self.counts = {}

    def exact_input(self, payload, case, phase):
        request_data = {key: payload[key] for key in ("model", "input", "text", "reasoning", "truncation")}
        signature = ESTIMATE["digest"](request_data)
        if signature in self.counts:
            return self.counts[signature]
        req = Request(
            "https://api.openai.com/v1/responses/input_tokens",
            data=compact(request_data).encode(),
            headers={"Authorization": "Bearer " + self.key, "Content-Type": "application/json"}, method="POST",
        )
        try:
            with BASE["OPENAI"].open(req, timeout=90) as reply:
                request_id = reply.headers.get("x-request-id")
                count = json.load(reply)["input_tokens"]
            if not isinstance(count, int) or count <= 0:
                raise ValueError("Invalid token count")
        except (HTTPError, URLError, OSError, ValueError, KeyError, TypeError) as error:
            raise RunError(f"무료 입력 토큰 계수 실패 {case} {phase} ({getattr(error, 'code', type(error).__name__)})") from None
        with (self.out_dir / "free-input-counts.jsonl").open("a", encoding="utf8") as output:
            output.write(compact({"case": case, "phase": phase, "request_id": request_id, "input_tokens": count}) + "\n")
        self.counts[signature] = count
        return count

    def generate_payload(self, payload, case, phase):
        input_bound = len(compact(payload).encode()) + 8192
        output_cost = payload["max_output_tokens"] * 500
        rate = 125 if "prompt_cache_key" in payload else 100
        if input_bound >= 272_000 or self.spent + input_bound * rate + output_cost > self.budget:
            input_bound = self.exact_input(payload, case, phase) + 512
        if input_bound >= 272_000:
            raise RunError(f"표준 입력 단가를 넘는 요청 {case} {phase}")
        result = self.post("responses", payload, input_bound * rate + output_cost, case, phase)
        if result.get("service_tier") not in (None, "default"):
            raise RunError("표준 처리 외의 요금 계층이 반환됐습니다.")
        return result


def summary_text(response):
    return "".join(
        block["text"] for message in response.get("output", []) if message.get("type") == "message"
        for block in message.get("content", []) if block.get("type") == "output_text"
    )


def summary_facts(response):
    text = summary_text(response)
    try:
        value = json.loads(text)
        return value["facts"] if isinstance(value.get("facts"), list) else []
    except (ValueError, TypeError, AttributeError):
        pass
    # Retain whole facts if the output reservation ended in the middle of the JSON array.
    marker = re.match(r'\s*\{\s*"facts"\s*:\s*\[', text)
    if not marker:
        return []
    facts, remainder = [], text[marker.end():].lstrip()
    decoder = json.JSONDecoder()
    while remainder.startswith("{"):
        try:
            fact, end = decoder.raw_decode(remainder)
        except ValueError:
            break
        facts.append(fact)
        remainder = remainder[end:].lstrip()
        if not remainder.startswith(","):
            break
        remainder = remainder[1:].lstrip()
    return facts


def valid_summary(response, allowed, limit):
    facts = []
    raw_facts = summary_facts(response)
    for fact in raw_facts:
        if not isinstance(fact, dict) or not isinstance(fact.get("behavior"), str) or not isinstance(fact.get("evidence"), list):
            continue
        if SENSITIVE.search(compact(fact)):
            continue
        evidence = []
        for cite in fact["evidence"]:
            if not isinstance(cite, dict) or not isinstance(cite.get("location"), str):
                continue
            path = cite.get("path")
            numbers = [int(value) for value in re.findall(r"[0-9]+", cite["location"]) if len(value) <= 9]
            if isinstance(path, str) and path in allowed and numbers and 1 <= min(numbers) <= max(numbers) <= allowed[path]:
                evidence.append({"path": path, "location": cite["location"]})
        if not evidence:
            continue
        fact = {"behavior": fact["behavior"], "evidence": evidence}
        if ESTIMATE["tokens"](compact(facts + [fact])) > limit:
            break
        facts.append(fact)
    return facts, len(raw_facts)


def verify_inputs():
    version, cases = prepare("holdout")
    plan = json.loads((HERE / "holdout-preflight.json").read_text())
    if version != plan["dataset_version"] or plan["total_cost_nanodollars"] > BUDGET or plan["a_cost_reference"]["calls"]:
        raise RunError("승인된 홀드아웃 예산 또는 입력 버전과 다릅니다.")
    inventory = json.loads((HERE / "corpus-inventory.json").read_text())
    trees = {case.id: PLAN["tree"](case.head, inventory["scopes"]) for case in cases}
    contents = PLAN["read_blobs"](sorted({
        blob for case in cases for path, (blob, _) in trees[case.id].items() if path not in case.omitted
    }))
    all_sources, all_groups = {}, {}
    for case, row in zip(cases, plan["cases"], strict=True):
        files = [{"path": path, "text": contents[blob]} for path, (blob, _) in sorted(trees[case.id].items()) if path not in case.omitted]
        if (case.id, case.head, ESTIMATE["digest"](case.common), ESTIMATE["digest"](files)) != (
            row["id"], row["head"], row["common_sha256"], row["source_sha256"]
        ):
            raise RunError(f"{case.id} 공통 입력 또는 소스가 로컬 예산 원본과 다릅니다.")
        if any(SENSITIVE.search(item["text"]) for item in files):
            raise RunError(f"{case.id} 원문 범위를 다시 확인해야 합니다.")
        all_sources[case.id] = files
        all_groups[case.id] = ESTIMATE["source_groups"](files)
    return version, cases, plan, all_sources, all_groups


def build_summary(network, case, groups, files, prior, out_dir, phase):
    assembled, sequence = [], []
    for group in groups:
        signature, _ = ESTIMATE["summarize_group"](group)
        if signature not in prior:
            response = network.generate_payload(
                response_body(ESTIMATE["B_BATCH_PROMPT"], {"sources": group}, ESTIMATE["B_FORMAT"], ESTIMATE["B_BATCH_OUTPUT"]),
                case.id, phase + "/batch",
            )
            allowed = {item["path"]: len(item["text"].splitlines()) for item in group}
            facts, raw_count = valid_summary(response, allowed, ESTIMATE["B_BATCH_OUTPUT"])
            prior[signature] = facts
            json_file(out_dir / f"B-batch-{signature}.json", {
                "case": case.id, "source_paths": list(allowed), "response": response,
                "raw_fact_count": raw_count, "accepted_fact_count": len(facts),
            })
        sequence.append(signature)
        assembled.append(prior[signature])
    merged = network.generate_payload(
        response_body(ESTIMATE["B_HEAD_PROMPT"], {"summaries": assembled}, ESTIMATE["B_FORMAT"], ESTIMATE["B_HEAD_OUTPUT"]),
        case.id, phase + "/merge",
    )
    allowed = {item["path"]: len(item["text"].splitlines()) for item in files}
    facts, raw_count = valid_summary(merged, allowed, ESTIMATE["B_HEAD_OUTPUT"])
    json_file(out_dir / f"{case.id}-B-summary.json", {
        "response": merged, "batch_digests": sequence, "raw_fact_count": raw_count,
        "accepted_fact_count": len(facts), "facts": facts,
    })
    return facts


def selector_payload(case, arm, context, key=None, shared=False):
    common = case.common if arm == "C0" else {**case.common, "retrieved": context}
    if key:
        marker = {"type": "input_text", "prompt_cache_breakpoint": {"mode": "explicit"}}
        if shared:
            varying = {name: value for name, value in common.items() if name != "catalog"}
            common = [{**marker, "text": compact({"catalog": common["catalog"]})}, {
                "type": "input_text", "text": compact(varying),
            }]
        else:
            common = [{**marker, "text": compact(common)}]
    return response_body(PLAN["INSTRUCTIONS"], common, PLAN["FORMAT"], PLAN["OUTPUT_LIMIT"], key)


def selection(network, case, arm, context, repetition, out_dir, phase=None, key=None, shared=False):
    phase = phase or f"{arm}/selection"
    payload = selector_payload(case, arm, context, key, shared)
    response = network.generate_payload(payload, case.id, phase)
    context_paths = (
        sorted({cite["path"] for fact in context for cite in fact["evidence"]})
        if arm == "B" else sorted({item["path"] for item in context})
    )
    diff_paths = [path for line in case.common["changed_paths"].splitlines() for path in line.split("\t")[1:]
                  if path not in case.omitted and ("--- a/" + path in case.common["diff"] or "+++ b/" + path in case.common["diff"])]
    selection_file = f"{case.id}-{phase.replace('/', '-')}-{repetition}.json"
    json_file(out_dir / selection_file, {
        "case": case.id, "phase": phase, "repeat": repetition, "arm": arm,
        "proposal": proposal(response), "context_paths": context_paths, "diff_paths": sorted(set(diff_paths)),
        "response": response, "payload_sha256": ESTIMATE["digest"](payload),
    })


def cache_trials(network, cases, context, plan, out_dir):
    earlier, target = cases[1:3]
    for rep in range(1, REPEATS + 1):
        same = f"qa06-same-{uuid4().hex}"
        selection(network, target, "D", context[target.id], rep, out_dir, "D/same/cold", same)
        selection(network, target, "D", context[target.id], rep, out_dir, "D/same/warm", same)
        if plan["d_cross_case"]["eligible"]:
            independent, shared = (f"qa06-cross-{uuid4().hex}" for _ in range(2))
            selection(network, target, "D", context[target.id], rep, out_dir, "D/cross/cold", independent, True)
            selection(network, earlier, "D", context[earlier.id], rep, out_dir, "D/cross/prime", shared, True)
            selection(network, target, "D", context[target.id], rep, out_dir, "D/cross/warm", shared, True)


def run_cases(network, cases, plan, sources, groups, out_dir):
    vectors, summaries, retrieved = {}, {}, {}
    for index, case in enumerate(cases):
        started = monotonic()
        fresh = [chunk for chunk in case.chunks if chunk.key not in vectors]
        for number, batch in enumerate(batches(fresh), start=1):
            output = network.embeddings([chunk.tokens for chunk in batch], case.id, "C1/index")
            vectors.update((chunk.key, vector) for chunk, vector in zip(batch, output, strict=True))
            with (out_dir / f"{case.id}-C1-index-{number:02}.f32").open("wb") as cache:
                for vector in output:
                    vector.tofile(cache)
        query = network.embeddings([case.query], case.id, "C1/query")[0]
        retrieved[case.id] = select_context(case, query, vectors)
        json_file(out_dir / f"{case.id}-C1-context.json", {
            "retrieved": retrieved[case.id], "preparation_ms": round((monotonic() - started) * 1000),
        })
        context = {"C0": [], "C1": retrieved[case.id], "B": build_summary(
            network, case, groups[case.id], sources[case.id], summaries, out_dir, "B/build" if index == 0 else "B/update"
        )}
        for repeat in range(REPEATS):
            offset = (index + repeat) % len(SELECTORS)
            for arm in islice(SELECTORS * 2, offset, offset + len(SELECTORS)):
                selection(network, case, arm, context[arm], repeat + 1, out_dir)
        print(compact({"completed_case": case.id, "calls": network.calls, "cost_usd": network.spent / 1e9}), flush=True)
    cache_trials(network, cases, retrieved, plan, out_dir)


def main():
    parser = ArgumentParser()
    parser.add_argument("--live", action="store_true")
    args = parser.parse_args()
    version, cases, plan, sources, groups = verify_inputs()
    if not args.live:
        print(compact({"status": "verified", "dataset_version": version, "cases": list(groups), "calls": plan["total_billable_calls"]}))
        return
    key = BASE["key_from_project"]()
    out_dir = PLAN["RUNS"] / datetime.now(timezone.utc).strftime("holdout-%Y%m%dT%H%M%S-%fZ")
    out_dir.mkdir(parents=True)
    json_file(out_dir / "preflight.json", plan)
    print(compact({"out_dir": str(out_dir), "status": "running"}), flush=True)
    network = HoldoutTransport(key, out_dir, plan["total_billable_calls"])
    problem = None
    try:
        run_cases(network, cases, plan, sources, groups, out_dir)
    except RunError as error:
        problem = str(error)
    result = {"status": "blocked" if problem else "complete", "stop_reason": problem,
              "budget_usd": BUDGET / 1e9, "confirmed_usage_cost_usd": network.spent / 1e9, "calls": network.calls}
    json_file(out_dir / "execution.json", result)
    print(compact(result), flush=True)
    if problem:
        raise SystemExit(1)


if __name__ == "__main__":
    main()
