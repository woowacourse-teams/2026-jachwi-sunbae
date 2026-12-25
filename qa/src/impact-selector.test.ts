import assert from "node:assert/strict";
import { test } from "node:test";

import { parseNameStatus } from "./impact-diff";
import { selectImpact } from "./impact-selector";

const catalog = ["F02-S01", "F02-S02", "F02-S03", "F03-S01", "F06-S01"];

test("Git 이름 변경·복사에서 두 경로를 보존하고 공백과 줄바꿈을 이름의 일부로 읽는다", () => {
  const output = [
    "M",
    "with space.ts",
    "R098",
    "old\nname.ts",
    "new name.ts",
    "C100",
    "origin.ts",
    "copy.ts",
    "D",
    "deleted.ts",
    "",
  ].join("\0");
  assert.deepEqual(parseNameStatus(output), [
    { status: "M", path: "with space.ts" },
    { status: "R098", previousPath: "old\nname.ts", path: "new name.ts" },
    { status: "C100", previousPath: "origin.ts", path: "copy.ts" },
    { status: "D", path: "deleted.ts" },
  ]);
  assert.throws(() => parseNameStatus(["R100", "only-source.ts", ""].join("\0")));
});

test("이름 변경의 이전 영역과 삭제된 파일의 영향을 함께 남긴다", () => {
  const previousPath = "frontend/src/features/auth/api/client.ts";
  const path = "frontend/src/features/property/ui/card.tsx";
  const deleted = "backend/src/main/java/com/jachwisunbae/checklist/ChecklistService.java";
  const report = selectImpact(
    [
      { status: "R100", previousPath, path },
      { status: "D", path: deleted },
    ],
    catalog,
  );

  assert.deepEqual(report.requiredScenarioIds, ["F02-S01", "F06-S01"]);
  assert.deepEqual(
    report.ruleMatches.map(({ paths }) => paths),
    [[previousPath], [path], [deleted]],
  );
  assert.ok(report.scenarioIds.includes("F03-S01"));
});

test("미분류 런타임 파일은 전체 카탈로그로 대체하고 이유 경로를 남긴다", () => {
  const path = "frontend/src/shared/data/cache.ts";
  const report = selectImpact([{ status: "M", path }], catalog);

  assert.equal(report.mode, "full");
  assert.deepEqual(report.scenarioIds, catalog);
  assert.deepEqual(report.fallbackPaths, [path]);
});

test("문서·제품 테스트만 바뀌면 아무 QA도 고르지 않고 카탈로그 밖 도메인은 검토 항목으로 남긴다", () => {
  const docs = selectImpact(
    [
      { status: "M", path: "README.md" },
      { status: "M", path: "frontend/test/focus.test.ts" },
    ],
    catalog,
  );
  assert.deepEqual(docs.scenarioIds, []);
  assert.equal(docs.ignoredPaths.length, 2);

  const uncovered = selectImpact(
    [{ status: "M", path: "backend/src/main/java/com/jachwisunbae/rental/RentalService.java" }],
    catalog,
  );
  assert.deepEqual(uncovered.scenarioIds, []);
  assert.equal(uncovered.ruleMatches[0]?.manualReview, true);
});

test("시나리오를 직접 수정하면 필수로 고르고 필수 ID가 없으면 전체 카탈로그를 반환한다", () => {
  const changed = { status: "M", path: "qa/tests/F06-S01-progress.spec.ts" };
  assert.deepEqual(selectImpact([changed], catalog).requiredScenarioIds, ["F06-S01"]);

  const missing = selectImpact([changed], ["F03-S01"]);
  assert.deepEqual(missing.scenarioIds, ["F03-S01"]);
  assert.deepEqual(missing.unavailableScenarioIds, ["F06-S01"]);
  assert.equal(missing.mode, "full");
});
