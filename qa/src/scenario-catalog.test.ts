import assert from "node:assert/strict";
import { test } from "node:test";

import { buildScenarioCatalog, readSpecIds, resolveScenarioSelection } from "./scenario-catalog";

const TEST_PATH = "qa/tests/F02-S01-property.spec.ts";
const DOC_PATH = "qa/docs/scenarios/F02-S01-property.md";

const automated = {
  path: DOC_PATH,
  markdown: [
    "# F02-S01 매물 등록",
    "",
    "| 항목 | 내용 |",
    "| --- | --- |",
    "| 근거 | AC-PROP-001 |",
    "| 상태 | 자동화 |",
    `| 실행 방식 | 수동, 자동(\`${TEST_PATH}\`) |`,
    "",
    "## 선정 메타데이터",
    "",
    "| 항목 | 내용 |",
    "| --- | --- |",
    "| 도메인 | property, map |",
    "| 위험도 | high |",
    "",
    "## Expected",
    "",
    "| ID | 기대 결과 | 근거 | 판정 방식 |",
    "| --- | --- | --- | --- |",
    "| E1 | 등록된다. | REQ-PROP-001 | 코드 |",
  ].join("\n"),
};

const catalogInput = {
  specIds: new Set(["AC-PROP-001", "REQ-PROP-001"]),
  testPaths: new Set([TEST_PATH]),
};

test("승인된 수동 시나리오와 자동 실행 가능한 시나리오를 구분한다", () => {
  const manual = {
    path: "qa/docs/scenarios/F02-S02-property-manual.md",
    markdown: automated.markdown
      .replace("# F02-S01", "# F02-S02")
      .replace("| 상태 | 자동화 |", "| 상태 | 승인 |")
      .replace(`수동, 자동(\`${TEST_PATH}\`)`, "수동"),
  };
  const draft = {
    path: "qa/docs/scenarios/F02-S03-property-draft.md",
    markdown: automated.markdown.replace("# F02-S01", "# F02-S03").replace("| 상태 | 자동화 |", "| 상태 | 초안 |"),
  };

  const catalog = buildScenarioCatalog({ ...catalogInput, sources: [draft, manual, automated] });

  assert.deepEqual(
    catalog.approved.map(({ id, testPath }) => [id, testPath]),
    [
      ["F02-S01", TEST_PATH],
      ["F02-S02", null],
    ],
  );
  assert.deepEqual(catalog.runnableIds, ["F02-S01"]);
  assert.deepEqual(catalog.approved[0]?.basisIds, ["AC-PROP-001", "REQ-PROP-001"]);
  assert.deepEqual(catalog.approved[0]?.domains, ["property", "map"]);
  assert.equal(catalog.approved[0]?.risk, "high");
  assert.deepEqual(catalog.issues, []);
});

test("같은 ID를 가진 두 문서 모두 카탈로그에서 제외한다", () => {
  const duplicate = { ...automated, path: "qa/docs/scenarios/F02-S01-duplicate.md" };
  const catalog = buildScenarioCatalog({ ...catalogInput, sources: [automated, duplicate] });

  assert.deepEqual(catalog.runnableIds, []);
  assert.deepEqual(
    catalog.issues.map(({ path }) => path),
    [DOC_PATH, duplicate.path],
  );
});

const invalidCases = [
  {
    name: "파일 이름에 ID가 없다",
    source: { ...automated, path: "qa/docs/scenarios/invalid.md" },
    reason: /ID가 없습니다/,
  },
  {
    name: "제목 ID가 다르다",
    source: { ...automated, markdown: automated.markdown.replace("# F02-S01", "# F02-S99") },
    reason: /일치하지 않습니다/,
  },
  {
    name: "Expected 근거가 명세에 없다",
    source: { ...automated, markdown: automated.markdown.replace("REQ-PROP-001", "REQ-PROP-099") },
    reason: /REQ-PROP-099/,
  },
  {
    name: "실행 파일이 없다",
    source: { ...automated, markdown: automated.markdown.replace("property.spec.ts", "missing.spec.ts") },
    reason: /찾을 수 없습니다/,
  },
] as const;

for (const { name, source, reason } of invalidCases) {
  test(`${name}면 승인 목록과 실행 후보에서 제외한다`, () => {
    const catalog = buildScenarioCatalog({ ...catalogInput, sources: [source] });

    assert.deepEqual(catalog.approved, []);
    assert.deepEqual(catalog.runnableIds, []);
    assert.equal(catalog.issues[0]?.path, source.path);
    assert.match(catalog.issues[0]?.reason ?? "", reason);
  });
}

test("제품 명세에 정의된 ID만 등록하고 본문이 인용한 ID는 무시한다", () => {
  assert.deepEqual(
    readSpecIds(
      [
        "- `REQ-PROP-001`: 등록한다.",
        "| AC-PROP-001 | 등록을 확인한다. |",
        "다른 명세의 `REQ-AUTH-999`를 참고한다.",
        "- 변경 이력에서 `POL-PROP-999`를 삭제했다.",
      ].join("\n"),
    ),
    ["REQ-PROP-001", "AC-PROP-001"],
  );
});

test("선정한 ID를 테스트 경로로 바꾸고, 하나라도 실행할 수 없으면 경로를 반환하지 않는다", () => {
  const catalog = buildScenarioCatalog({ ...catalogInput, sources: [automated] });

  assert.deepEqual(resolveScenarioSelection(catalog, { scenarioIds: ["F02-S01"] }), {
    ok: true,
    testPaths: [TEST_PATH],
  });
  const invalid = resolveScenarioSelection(catalog, { scenarioIds: ["F02-S01", "F02-S99"] });
  assert.equal(invalid.ok, false);
  if (!invalid.ok) assert.match(invalid.errors.join("\n"), /F02-S99/);
});

test("빈 선정과 중복 ID는 Playwright 실행 계획을 만들지 않는다", () => {
  const catalog = buildScenarioCatalog({ ...catalogInput, sources: [automated] });

  assert.equal(resolveScenarioSelection(catalog, { scenarioIds: [] }).ok, false);
  assert.equal(resolveScenarioSelection(catalog, { scenarioIds: ["F02-S01", "F02-S01"] }).ok, false);
});
