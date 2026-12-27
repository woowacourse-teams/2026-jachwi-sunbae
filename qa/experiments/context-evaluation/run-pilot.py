from argparse import ArgumentParser
from array import array
from collections import deque
from datetime import datetime, timezone
import json
from math import sqrt
import os
import re
import shlex
from time import monotonic, sleep
from urllib.error import HTTPError, URLError
from urllib.request import HTTPRedirectHandler, Request, build_opener

from pilot_inputs import GEN, HERE, PLAN, ROOT, batches, compact, prepare, select_context
from pilot_scores import proposal, score

BUDGET = 100_000_000
REQUEST_LIMIT = 35
GEN_MODEL, EMBED_MODEL = "gpt-6-luna", "text-embedding-3-small"


class PilotError(Exception):
    pass


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


OPENAI = build_opener(NoRedirect())


def key_from_project():
    key = os.environ.get("OPENAI_API_KEY", "").strip()
    if key:
        return key
    file = ROOT / "qa" / ".env"
    if file.is_file():
        for line in file.read_text().splitlines():
            name, sep, value = line.strip().removeprefix("export ").partition("=")
            if sep and name.strip() == "OPENAI_API_KEY":
                tokens = shlex.split(value, comments=True)
                if len(tokens) == 1 and tokens[0].strip():
                    return tokens[0].strip()
    raise PilotError("qa/.env 또는 환경에 OPENAI_API_KEY가 필요합니다.")


def json_file(path, data):
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf8")


def generation_cost(usage):
    details = usage.get("input_tokens_details") or {}
    cached = details.get("cached_tokens", 0)
    written = details.get("cache_write_tokens", 0)
    write_details = details.get("cache_write_tokens_details") or {}
    twelve_hour = write_details.get("ttl_12h_tokens", 0)
    ordinary = usage["input_tokens"] - cached - written
    if ordinary < 0 or cached < 0 or not 0 <= twelve_hour <= written or usage["output_tokens"] < 0:
        raise PilotError("응답 사용량이 요금 항목과 일치하지 않습니다.")
    return ordinary * 100 + cached * 10 + (written - twelve_hour) * 125 + twelve_hour * 250 + usage["output_tokens"] * 500


class Transport:
    def __init__(self, key, out_dir, budget=BUDGET, request_limit=REQUEST_LIMIT):
        self.key = key
        self.out_dir = out_dir
        self.budget = budget
        self.request_limit = request_limit
        self.spent = 0
        self.calls = 0
        self.usage = []
        self.embedding_history = deque()

    def record(self, event):
        self.usage.append(event)
        with (self.out_dir / "requests.jsonl").open("a", encoding="utf8") as output:
            output.write(compact(event) + "\n")

    def pace_embedding(self, tokens):
        while True:
            current = monotonic()
            while self.embedding_history and current - self.embedding_history[0][0] >= 60:
                self.embedding_history.popleft()
            if sum(size for _, size in self.embedding_history) + tokens <= 800_000:
                self.embedding_history.append((current, tokens))
                return
            sleep(min(30, max(0.1, 60 - (current - self.embedding_history[0][0]))))

    def post(self, route, payload, reserve, case, phase):
        if self.calls >= self.request_limit or self.spent + reserve > self.budget:
            raise PilotError("다음 요청이 파일럿의 비용 또는 호출 한도를 넘습니다.")
        self.calls += 1
        item = {
            "number": self.calls, "route": route, "case": case, "phase": phase,
            "reserve_usd": reserve / 1e9,
        }
        request = Request(
            f"https://api.openai.com/v1/{route}",
            data=compact(payload).encode(),
            headers={"Authorization": "Bearer " + self.key, "Content-Type": "application/json"},
            method="POST",
        )
        started = monotonic()
        try:
            with OPENAI.open(request, timeout=150) as received:
                request_id = received.headers.get("x-request-id")
                result = json.load(received)
            usage = result["usage"]
            cost = usage["prompt_tokens"] * 20 if route == "embeddings" else generation_cost(usage)
        except HTTPError as error:
            try:
                problem = json.load(error).get("error", {})
            except (ValueError, AttributeError):
                problem = {}
            diagnostics = {
                field: value for field in ("type", "code", "param")
                if isinstance(problem, dict)
                and isinstance((value := problem.get(field)), str)
                and re.fullmatch(r"[A-Za-z][A-Za-z0-9_.\[\]-]{0,79}", value)
            }
            self.record({
                **item, "status": "http-error", "http": error.code,
                "request_id": error.headers.get("x-request-id"), "error": diagnostics,
            })
            code = diagnostics.get("code") or diagnostics.get("type") or "unknown"
            raise PilotError(f"{phase} {case} 요청이 HTTP {error.code} ({code})로 중단됐습니다.") from None
        except (URLError, OSError, ValueError, KeyError, TypeError, PilotError):
            self.record({**item, "status": "usage-unavailable"})
            raise PilotError(f"{phase} {case}의 과금 여부를 확인할 수 없어 중단했습니다.") from None
        self.spent += cost
        self.record({
            **item, "status": "usage-recorded", "request_id": request_id, "model": result.get("model"),
            "usage": usage, "cost_usd": cost / 1e9, "elapsed_ms": round((monotonic() - started) * 1000),
        })
        if cost > reserve or self.spent > self.budget:
            raise PilotError("실제 사용량이 요청 예약 비용을 넘어 나머지 호출을 중단했습니다.")
        return result

    def embeddings(self, tokens, case, phase):
        count = sum(map(len, tokens))
        self.pace_embedding(count)
        result = self.post("embeddings", {"model": EMBED_MODEL, "input": tokens, "encoding_format": "float"}, count * 20, case, phase)
        vectors = []
        for row in sorted(result["data"], key=lambda x: x["index"]):
            vector = row["embedding"]
            norm = sqrt(sum(value * value for value in vector))
            if len(vector) != 1536 or not norm > 0:
                raise PilotError("임베딩 차원이나 길이가 일치하지 않습니다.")
            vectors.append(array("f", (value / norm for value in vector)))
        if len(vectors) != len(tokens):
            raise PilotError("임베딩 응답 수가 요청과 일치하지 않습니다.")
        return vectors

    def generate(self, case, arm, context):
        common = case.common if arm == "C0" else {**case.common, "retrieved": context}
        payload = {
            "model": GEN_MODEL,
            "service_tier": "default",
            "store": False,
            "truncation": "disabled",
            "input": [
                {"role": "developer", "content": PLAN["INSTRUCTIONS"]},
                {"role": "user", "content": compact(common)},
            ],
            "text": {"format": PLAN["FORMAT"]},
            "reasoning": {"effort": "low"},
            "max_output_tokens": PLAN["OUTPUT_LIMIT"],
            "prompt_cache_options": {"mode": "explicit", "ttl": "30m"},
        }
        reserve_input = len(compact(payload).encode()) + 8192
        if reserve_input >= 272_000:
            raise PilotError("선정 요청이 단가 구간 또는 안전 입력 상한을 넘습니다.")
        reserve = reserve_input * 125 + PLAN["OUTPUT_LIMIT"] * 500
        result = self.post("responses", payload, reserve, case.id, arm)
        if result.get("service_tier") not in (None, "default"):
            raise PilotError("표준 처리 외의 요금 계층이 반환됐습니다.")
        return {"proposal": proposal(result), "response_id": result.get("id"),
                "model_status": result.get("status"),
                "context_paths": [entry["path"] for entry in context]}


def preflight(version, cases):
    seen = set()
    rows = []
    for case in cases:
        fresh = [chunk for chunk in case.chunks if chunk.key not in seen]
        seen.update(chunk.key for chunk in fresh)
        rows.append({
            "case": case.id, "head": case.head, "base": case.base, "c0_local_tokens": case.estimated_c0_tokens,
            "query_tokens": len(case.query), "index_tokens": sum(len(c.tokens) for c in fresh),
            "index_calls": sum(1 for _ in batches(fresh)), "source_exclusions": case.omitted,
        })
    calls = 3 * len(cases) + sum(row["index_calls"] for row in rows)
    if calls > REQUEST_LIMIT:
        raise PilotError("사전 검사에서 호출 한도를 넘었습니다.")
    return {"dataset_version": version, "budget_usd": BUDGET / 1e9, "calls_planned": calls, "cases": rows}


def live(key, version, cases, planning):
    out_dir = PLAN["RUNS"] / datetime.now(timezone.utc).strftime("pilot-%Y%m%dT%H%M%S-%fZ")
    out_dir.mkdir(parents=True)
    json_file(out_dir / "preflight.json", planning)
    network = Transport(key, out_dir)
    vectors, runs = {}, {}
    problem = None
    summary = None
    try:
        for index, case in enumerate(cases):
            fresh = [chunk for chunk in case.chunks if chunk.key not in vectors]
            for batch in batches(fresh):
                embeddings = network.embeddings([chunk.tokens for chunk in batch], case.id, "index")
                vectors.update((chunk.key, vector) for chunk, vector in zip(batch, embeddings))
            query = network.embeddings([case.query], case.id, "query")[0]
            context = select_context(case, query, vectors)
            for arm in (("C0", "C1") if index % 2 == 0 else ("C1", "C0")):
                answer = network.generate(case, arm, context if arm == "C1" else [])
                runs[(arm, case.id)] = answer
                json_file(out_dir / f"{case.id}-{arm}.json", answer)
        summary = score(version, runs, cases)
    except PilotError as error:
        problem = str(error)
    result = {
        "status": "complete" if summary is not None else "blocked",
        "stop_reason": problem, "dataset_version": version, "calls": network.calls,
        "confirmed_usage_cost_usd": network.spent / 1e9,
        "breakdown": {
            phase: {
                "request_count": sum(row["phase"] == phase for row in network.usage),
                "input_tokens": sum(row.get("usage", {}).get("input_tokens", row.get("usage", {}).get("prompt_tokens", 0))
                                    for row in network.usage if row["phase"] == phase),
                "output_tokens": sum(row.get("usage", {}).get("output_tokens", 0) for row in network.usage if row["phase"] == phase),
                "cost_usd": round(sum(row.get("cost_usd", 0) for row in network.usage if row["phase"] == phase), 9),
            } for phase in ("C0", "C1", "index", "query")
        },
        "scores": summary,
    }
    json_file(out_dir / "results.json", result)
    print(json.dumps({"directory": str(out_dir), "status": result["status"],
                      "stop_reason": problem, "confirmed_usage_cost_usd": result["confirmed_usage_cost_usd"]}, ensure_ascii=False))
    if problem is not None:
        raise SystemExit(1)


def main():
    parser = ArgumentParser()
    parser.add_argument("--live", action="store_true")
    args = parser.parse_args()
    key = key_from_project() if args.live else None
    version, cases = prepare()
    plan = preflight(version, cases)
    if key is None:
        print(json.dumps(plan, ensure_ascii=False, indent=2))
    else:
        live(key, version, cases, plan)


if __name__ == "__main__":
    try:
        main()
    except PilotError as error:
        raise SystemExit(str(error)) from None
