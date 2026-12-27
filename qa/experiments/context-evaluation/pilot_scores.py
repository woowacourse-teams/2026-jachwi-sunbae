import json
import re

from pilot_inputs import FROZEN


def proposal(response):
    if response.get("status") != "completed":
        return None
    texts = [
        block["text"] for message in response.get("output", [])
        if message.get("type") == "message"
        for block in message.get("content", [])
        if block.get("type") == "output_text" and isinstance(block.get("text"), str)
    ]
    try:
        result = json.loads("".join(texts))
    except ValueError:
        return None
    arrays = ("scenarioIds", "reasons", "manualReview")
    if not isinstance(result, dict) or any(not isinstance(result.get(k), list) for k in arrays):
        return None
    if not all(isinstance(item, str) for item in result["scenarioIds"]):
        return None
    return result


def metric(rows):
    hits = required = relevant = selected = 0
    high = []
    for row in rows:
        hits += row["required_hits"]
        required += row["required_total"]
        relevant += row["relevant_hits"]
        selected += len(row["selected"])
        high.extend({"case": row["case"], "scenario": sid} for sid in row["high_misses"])
    return {
        "recall": {"hits": hits, "total": required, "rate": hits / required if required else None},
        "precision": {"hits": relevant, "total": selected, "rate": relevant / selected if selected else None},
        "high_misses": high,
        "cases": rows,
    }


def score(version, runs, prepared, arms=("C0", "C1")):
    label_data = json.loads((FROZEN / "labels.approved.json").read_text())
    if label_data["datasetVersion"] != version or label_data["review"]["status"] != "approved":
        raise ValueError("Scoring requires approved labels for this version")
    labels = {entry["id"]: entry for entry in label_data["cases"]}
    baseline = json.loads((FROZEN / "qa05-rule-outcomes.json").read_text())
    if baseline["datasetVersion"] != version:
        raise ValueError("Baseline dataset version differs")
    rule_ids = {
        row["id"]: set(row["result"]["scenarioIds"])
        for group in baseline["evaluations"] for row in group["cases"]
    }
    rows = {}
    for arm in arms:
        raw, guarded = [], []
        for case in prepared:
            label = labels[case.id]
            required = {s["scenarioId"] for s in label["required"]}
            high = {s["scenarioId"] for s in label["required"] if s["priority"] == "high"}
            accepted = required | {s["scenarioId"] for s in label["related"]}
            universe = {s["id"] for s in case.common["catalog"]}
            response = runs[(arm, case.id)]
            answer = response["proposal"]
            selected = set(answer["scenarioIds"]) if answer is not None else set()
            evidence_paths = set(response["context_paths"])
            evidence_paths.update(response.get(
                "diff_paths", (name for row in case.common["changed_paths"].splitlines() for name in row.split("\t")[1:])
            ))
            evidence_paths.update(s["docPath"] for s in case.common["catalog"])
            supported = set()
            if answer is not None:
                for reason in answer["reasons"]:
                    if not isinstance(reason, dict) or reason.get("scenarioId") not in selected:
                        continue
                    if any(
                        isinstance(cite, dict) and cite.get("path") in evidence_paths
                        and isinstance(cite.get("location"), str) and bool(re.search(r"\S", cite["location"]))
                        for cite in reason.get("evidence", [])
                    ):
                        supported.add(reason["scenarioId"])
            for group, candidates in (
                (raw, selected),
                (guarded, rule_ids[case.id] | (selected & universe & supported)),
            ):
                group.append({
                    "case": case.id,
                    "selected": sorted(candidates),
                    "required_hits": len(required & candidates),
                    "required_total": len(required),
                    "relevant_hits": len(accepted & candidates),
                    "required_misses": sorted(required - candidates),
                    "high_misses": sorted(high - candidates),
                    "false_positives": sorted(candidates - accepted),
                    "invalid_ids": sorted(candidates - universe),
                    "answer_valid": answer is not None,
                })
        rows[arm] = {"model_proposal": metric(raw), "guarded_preview": metric(guarded)}
    return rows
