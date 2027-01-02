import { readFileSync } from "node:fs";

import { readImpactDiff } from "./impact-diff";
import { IMPACT_RULES_VERSION, selectImpact } from "./impact-selector";

type Split = "calibration" | "holdout";
type Case = { readonly id: string; readonly split: Split; readonly base: string; readonly head: string };
type Label = { readonly scenarioId: string; readonly priority: "high" | "medium" | "low" };

class DatasetError extends Error {}

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === "object" && value !== null && !Array.isArray(value);

const readJson = (path: string): unknown => JSON.parse(readFileSync(path, "utf8"));
const isId = (value: unknown): value is string => typeof value === "string" && /^F\d{2}-S\d{2}$/.test(value);
const isSha = (value: unknown): value is string => typeof value === "string" && /^[0-9a-f]{40}$/.test(value);
const isSplit = (value: unknown): value is Split => value === "calibration" || value === "holdout";

const readInputs = (path: string) => {
  const data = readJson(path);
  if (
    !isRecord(data) ||
    typeof data.datasetVersion !== "string" ||
    !Array.isArray(data.catalog) ||
    !Array.isArray(data.cases)
  )
    throw new DatasetError("입력 매니페스트에 버전, 카탈로그와 사례가 필요합니다.");
  const caseIds = new Set<string>();
  const scenarioIds = new Set<string>();
  for (const row of data.catalog) {
    if (!isRecord(row) || !isId(row.id) || scenarioIds.has(row.id))
      throw new DatasetError("카탈로그 ID가 유효하지 않습니다.");
    scenarioIds.add(row.id);
  }
  const cases: Case[] = [];
  for (const row of data.cases) {
    if (
      !isRecord(row) ||
      typeof row.id !== "string" ||
      caseIds.has(row.id) ||
      !isSplit(row.split) ||
      !isSha(row.base) ||
      !isSha(row.head)
    )
      throw new DatasetError("사례 ID, 평가군 또는 고정 커밋이 유효하지 않습니다.");
    caseIds.add(row.id);
    cases.push({ id: row.id, split: row.split, base: row.base, head: row.head });
  }
  return { version: data.datasetVersion, scenarioIds: [...scenarioIds], cases };
};

const parseLabel = (value: unknown): Label => {
  if (
    !isRecord(value) ||
    !isId(value.scenarioId) ||
    (value.priority !== "high" && value.priority !== "medium" && value.priority !== "low")
  ) {
    throw new DatasetError("라벨의 시나리오 ID 또는 중요도가 유효하지 않습니다.");
  }
  return { scenarioId: value.scenarioId, priority: value.priority };
};

const readApprovedLabels = (path: string, inputs: ReturnType<typeof readInputs>) => {
  const data = readJson(path);
  if (
    !isRecord(data) ||
    data.datasetVersion !== inputs.version ||
    !isRecord(data.review) ||
    data.review.status !== "approved" ||
    typeof data.review.reviewedBy !== "string" ||
    !data.review.reviewedBy ||
    typeof data.review.reviewedAt !== "string" ||
    !data.review.reviewedAt ||
    !Array.isArray(data.cases)
  ) {
    throw new DatasetError("평가 입력과 같은 버전의 승인된 라벨이 필요합니다.");
  }
  const catalog = new Set(inputs.scenarioIds);
  const caseIds = new Set(inputs.cases.map(({ id }) => id));
  const labels = new Map<string, { required: Label[]; related: Label[] }>();
  for (const row of data.cases) {
    if (
      !isRecord(row) ||
      typeof row.id !== "string" ||
      !caseIds.has(row.id) ||
      labels.has(row.id) ||
      !Array.isArray(row.required) ||
      !Array.isArray(row.related)
    )
      throw new DatasetError("사례와 라벨이 일치하지 않습니다.");
    const required = row.required.map(parseLabel);
    const related = row.related.map(parseLabel);
    const ids = [...required, ...related].map(({ scenarioId }) => scenarioId);
    if (new Set(ids).size !== ids.length || ids.some((id) => !catalog.has(id))) {
      throw new DatasetError(`${row.id} 라벨에 중복 또는 미등록 ID가 있습니다.`);
    }
    labels.set(row.id, { required, related });
  }
  if (labels.size !== inputs.cases.length) throw new DatasetError("라벨이 누락된 사례가 있습니다.");
  return labels;
};

const elapsed = (start: number): number => Math.round((performance.now() - start) * 1000) / 1000;

const predict = (entry: Case, scenarioIds: readonly string[]) => {
  const diffStarted = performance.now();
  const diff = readImpactDiff(entry.base, entry.head);
  const diffMs = elapsed(diffStarted);
  const selectStarted = performance.now();
  const result = selectImpact(diff.changes, scenarioIds);
  return {
    id: entry.id,
    split: entry.split,
    base: diff.base,
    head: diff.head,
    diffMs,
    selectionMs: elapsed(selectStarted),
    result,
  };
};

const score = (
  prediction: ReturnType<typeof predict>,
  expected: { readonly required: readonly Label[]; readonly related: readonly Label[] },
) => {
  const { result } = prediction;
  const selected = new Set<string>(result.scenarioIds);
  const required = expected.required.map(({ scenarioId }) => scenarioId);
  const allowed = new Set([...required, ...expected.related.map(({ scenarioId }) => scenarioId)]);
  const missed = required.filter((id) => !selected.has(id));
  const highPriorityMissed = expected.required
    .filter(({ scenarioId, priority }) => priority === "high" && !selected.has(scenarioId))
    .map(({ scenarioId }) => scenarioId);
  return {
    ...prediction,
    required,
    related: expected.related.map(({ scenarioId }) => scenarioId),
    missed,
    highPriorityMissed,
    falsePositives: [...selected].filter((id) => !allowed.has(id)),
    expectedEmpty: allowed.size === 0,
  };
};

const summarize = (rows: readonly ReturnType<typeof score>[]) => {
  const required = rows.reduce((sum, row) => sum + row.required.length, 0);
  const missed = rows.reduce((sum, row) => sum + row.missed.length, 0);
  const selected = rows.reduce((sum, row) => sum + row.result.scenarioIds.length, 0);
  const extra = rows.reduce((sum, row) => sum + row.falsePositives.length, 0);
  return {
    caseCount: rows.length,
    requiredRecall: {
      hits: required - missed,
      total: required,
      ratio: required === 0 ? null : (required - missed) / required,
    },
    precision: {
      hits: selected - extra,
      total: selected,
      ratio: selected === 0 ? null : (selected - extra) / selected,
    },
    highPriorityMisses: rows.flatMap((row) => row.highPriorityMissed.map((id) => ({ caseId: row.id, scenarioId: id }))),
    emptyCases: {
      total: rows.filter((row) => row.expectedEmpty).length,
      matched: rows.filter((row) => row.expectedEmpty && row.result.scenarioIds.length === 0).length,
    },
  };
};

const [, , inputsPath, labelsPath, split = "all", ...extra] = process.argv;
if (inputsPath === undefined || labelsPath === undefined || (split !== "all" && !isSplit(split)) || extra.length > 0) {
  console.error("사용법: npm run impact:evaluate -- <확정 입력 JSON> <확정 라벨 JSON> [calibration|holdout|all]");
  process.exitCode = 1;
} else {
  const inputs = readInputs(inputsPath);
  const predictions = inputs.cases
    .filter((entry) => split === "all" || entry.split === split)
    .map((entry) => predict(entry, inputs.scenarioIds));
  const labels = readApprovedLabels(labelsPath, inputs);
  const rows = predictions.map((prediction) => {
    const expected = labels.get(prediction.id);
    if (expected === undefined) throw new DatasetError(`${prediction.id} 라벨이 누락되었습니다.`);
    return score(prediction, expected);
  });
  const summaries = ["calibration", "holdout"].flatMap((name) => {
    const group = rows.filter((row) => row.split === name);
    return group.length === 0 ? [] : [{ split: name, ...summarize(group) }];
  });
  console.log(
    JSON.stringify(
      { datasetVersion: inputs.version, rulesVersion: IMPACT_RULES_VERSION, summaries, cases: rows },
      null,
      2,
    ),
  );
}
