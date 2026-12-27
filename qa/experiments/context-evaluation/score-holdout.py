from argparse import ArgumentParser
from collections import defaultdict
import json
from pathlib import Path
from runpy import run_path
from statistics import median

from pilot_inputs import FROZEN, HERE, prepare
from pilot_scores import metric, proposal, score

BASE = run_path(str(HERE / "run-pilot.py"))
ARMS = ("C0", "C1", "B")
D_PHASES = ("D/same/cold", "D/same/warm", "D/cross/cold", "D/cross/warm")


def raw_score(version, raw, cases):
    available = [case for case in cases if case.id in raw]
    if not available:
        return None
    return score(version, {("arm", case.id): raw[case.id] for case in available}, available, ("arm",))["arm"]


def combine(repetitions, kind):
    rows = [{**row, "repeat": number} for number, run in repetitions.items() if run for row in run[kind]["cases"]]
    aggregate = metric(rows)
    for label in ("recall", "precision"):
        rates = [run[kind][label]["rate"] for run in repetitions.values() if run and run[kind][label]["rate"] is not None]
        aggregate[label]["repeat_median"] = median(rates) if rates else None
    return aggregate


def timing_and_usage(events):
    rows = [row for row in events if row["status"] == "usage-recorded"]
    source = {key: 0 for key in ("input_tokens", "output_tokens", "cache_read_tokens", "cache_write_tokens", "cost_nanodollars")}
    times = []
    for row in rows:
        usage = row["usage"]
        details = usage.get("input_tokens_details") or {}
        cost = usage["prompt_tokens"] * 20 if row["route"] == "embeddings" else BASE["generation_cost"](usage)
        if cost != round(row["cost_usd"] * 1e9):
            raise ValueError("Request cost does not match usage")
        source["cost_nanodollars"] += cost
        source["input_tokens"] += usage.get("input_tokens", usage.get("prompt_tokens", 0))
        source["output_tokens"] += usage.get("output_tokens", 0)
        source["cache_read_tokens"] += details.get("cached_tokens", 0)
        source["cache_write_tokens"] += details.get("cache_write_tokens", 0)
        times.append(row["elapsed_ms"])
    return {
        **source, "calls": len(events), "responses_with_usage": len(rows),
        "median_ms": median(times) if times else None, "elapsed_ms_total": sum(times),
        "cache_hits": sum(bool((row["usage"].get("input_tokens_details") or {}).get("cached_tokens", 0)) for row in rows),
    }


def evaluate(directory):
    version, cases = prepare("holdout")
    plan = json.loads((directory / "preflight.json").read_text())
    execution = json.loads((directory / "execution.json").read_text())
    if version != plan["dataset_version"]:
        raise ValueError("Dataset mismatch")
    repetitions = range(1, plan["repeats"] + 1)
    events = [json.loads(line) for line in (directory / "requests.jsonl").read_text().splitlines()]
    if execution["calls"] != len(events) or any(row["phase"].startswith("A/") for row in events):
        raise ValueError("Request count differs or includes A")
    total = timing_and_usage(events)
    if total["cost_nanodollars"] != round(execution["confirmed_usage_cost_usd"] * 1e9):
        raise ValueError("Aggregate cost differs")
    per_arm = defaultdict(list)
    per_phase = defaultdict(list)
    for event in events:
        per_arm[event["phase"].split("/", 1)[0]].append(event)
        per_phase[event["phase"]].append(event)

    baseline_data = json.loads((FROZEN / "qa05-rule-outcomes.json").read_text())
    reference = {
        row["id"]: {"proposal": {"scenarioIds": row["result"]["scenarioIds"], "reasons": []}, "context_paths": []}
        for group in baseline_data["evaluations"] for row in group["cases"]
    }
    arm_scores = {"R": raw_score(version, reference, cases)}
    for phase in [f"{arm}/selection" for arm in ARMS] + list(D_PHASES):
        picked = defaultdict(dict)
        for case in cases:
            for repeat in repetitions:
                result_file = directory / f"{case.id}-{phase.replace('/', '-')}-{repeat}.json"
                if not result_file.is_file():
                    continue
                item = json.loads(result_file.read_text())
                if item["proposal"] != proposal(item["response"]):
                    raise ValueError(f"Raw response does not match {result_file.name}")
                picked[repeat][case.id] = item
        scored = {repeat: raw_score(version, picked[repeat], cases) for repeat in repetitions}
        if any(scored.values()):
            arm_scores[phase] = {
                "repetitions": scored,
                "model_proposal": combine(scored, "model_proposal"),
                "guarded_preview": combine(scored, "guarded_preview"),
            }
    missing = {arm: len(cases) * len(repetitions) - len(arm_scores.get(f"{arm}/selection", {}).get("model_proposal", {}).get("cases", []))
               for arm in ARMS}
    summary_stats = defaultdict(lambda: {"calls": 0, "incomplete": 0, "zero_facts": 0})
    for file in list(directory.glob("B-batch-*.json")) + list(directory.glob("C??-B-summary.json")):
        item = json.loads(file.read_text())
        key = "batch" if file.name.startswith("B-batch") else "merge"
        row = summary_stats[key]
        row["calls"] += 1
        row["incomplete"] += item["response"].get("status") != "completed"
        row["zero_facts"] += item["accepted_fact_count"] == 0
    return {
        "dataset_version": version, "cases": [case.id for case in cases], "execution": execution,
        "a_cost_reference": plan["a_cost_reference"], "usage": total,
        "arm_usage": {arm: timing_and_usage(rows) for arm, rows in per_arm.items()},
        "phase_usage": {phase: timing_and_usage(rows) for phase, rows in per_phase.items()},
        "summary_quality": dict(summary_stats), "missing_selection_trials": missing, "scores": arm_scores,
    }


if __name__ == "__main__":
    cli = ArgumentParser()
    cli.add_argument("directory", type=Path)
    args = cli.parse_args()
    scores = evaluate(args.directory)
    BASE["json_file"](args.directory / "results.json", scores)
    print(json.dumps({"directory": str(args.directory), "usage": scores["usage"], "missing": scores["missing_selection_trials"]}))
