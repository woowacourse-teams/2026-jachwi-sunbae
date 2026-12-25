import { readdirSync, readFileSync } from "node:fs";
import { basename, resolve } from "node:path";

import {
  isApprovedScenarioStatus,
  parseScenarioDoc,
  readScenarioSources,
  scenarioIdFromFile,
  type ScenarioSource,
} from "./scenario-doc";

const REPO_ROOT = resolve(__dirname, "../..");
const SPEC_DIR = resolve(REPO_ROOT, "docs/product/specs");
const SPEC_ID = "(?:AC|REQ|POL)-[A-Z]+-\\d{3}";

type ScenarioRisk = "high" | "medium" | "low";

type CatalogScenario = {
  readonly id: string;
  readonly title: string;
  readonly status: "승인" | "자동화";
  readonly basisIds: readonly string[];
  readonly domains: readonly string[];
  readonly risk: ScenarioRisk;
  readonly docPath: string;
  readonly testPath: string | null;
};

type ScenarioCatalog = {
  readonly approved: readonly CatalogScenario[];
  readonly runnableIds: readonly string[];
  readonly issues: readonly { readonly path: string; readonly reason: string }[];
};

export type ScenarioSelection = {
  readonly scenarioIds: readonly string[];
};

type ResolvedSelection =
  | { readonly ok: true; readonly testPaths: readonly string[] }
  | { readonly ok: false; readonly errors: readonly string[] };

export const readSpecIds = (markdown: string): string[] => {
  const declarations = /^[ \t]*(?:-[ \t]+`([^`]+)`:|\|[ \t]*([^|]+?)[ \t]*\|)/gm;
  const specId = new RegExp(`^${SPEC_ID}$`);
  return [...markdown.matchAll(declarations)].map((match) => match[1] ?? match[2]).filter((id) => specId.test(id));
};

type CatalogInput = {
  readonly sources: readonly ScenarioSource[];
  readonly specIds: ReadonlySet<string>;
  readonly testPaths: ReadonlySet<string>;
};

export const buildScenarioCatalog = ({ sources, specIds, testPaths }: CatalogInput): ScenarioCatalog => {
  const approved: CatalogScenario[] = [];
  const issues: { path: string; reason: string }[] = [];
  const sourcesById = new Map<string, [ScenarioSource, ...ScenarioSource[]]>();

  for (const source of sources) {
    const id = scenarioIdFromFile(basename(source.path));
    if (id === undefined) {
      issues.push({ path: source.path, reason: "파일 이름에 Scenario ID가 없습니다." });
      continue;
    }
    const group = sourcesById.get(id);
    if (group === undefined) sourcesById.set(id, [source]);
    else group.push(source);
  }

  for (const [id, [source, ...duplicates]] of [...sourcesById].sort(([a], [b]) => a.localeCompare(b))) {
    if (duplicates.length > 0) {
      for (const duplicate of [source, ...duplicates]) {
        issues.push({ path: duplicate.path, reason: `${id} ID가 중복됩니다.` });
      }
      continue;
    }

    const doc = parseScenarioDoc(id, source);
    const reasons: string[] = [];
    if (!doc.markdown.startsWith(`# ${id} `)) reasons.push("문서 제목의 ID가 파일 이름과 일치하지 않습니다.");
    if (!isApprovedScenarioStatus(doc.status)) {
      if (doc.status !== "초안") reasons.push("상태는 초안, 승인, 자동화 중 하나여야 합니다.");
      issues.push(...reasons.map((reason) => ({ path: doc.path, reason })));
      continue;
    }

    const basisRows = [doc.basis, ...doc.expected.map((item) => item.basis ?? "")];
    const basisRef = new RegExp(`\\b${SPEC_ID}\\b`, "g");
    const refs = basisRows.map((basis) => basis.match(basisRef) ?? []);
    const basisIds = [...new Set(refs.flat())].sort();
    if (doc.expected.length === 0 || refs.some((row) => row.length === 0)) {
      reasons.push("머리 표와 모든 Expected에 명세 ID가 있어야 합니다.");
    }
    const unknownIds = basisIds.filter((basisId) => !specIds.has(basisId));
    if (unknownIds.length > 0) reasons.push(`제품 명세에서 찾을 수 없는 ID: ${unknownIds.join(", ")}`);

    const domains = doc.domains.split(",").map((domain) => domain.trim());
    if (domains.some((domain) => !/^[a-z][a-z0-9]*(?:-[a-z0-9]+)*$/.test(domain))) {
      reasons.push("도메인은 쉼표로 구분한 영문 식별자여야 합니다.");
    }
    const risk = doc.risk;
    const validRisk = risk === "high" || risk === "medium" || risk === "low";
    if (!validRisk) reasons.push("위험도는 high, medium, low 중 하나여야 합니다.");

    const testPath = /^(?:수동, )?자동\(`(qa\/tests\/[^/`]+\.spec\.ts)`\)$/.exec(doc.execution)?.[1] ?? null;
    if (testPath === null) {
      if (doc.status !== "승인" || doc.execution !== "수동") reasons.push("실행 방식에 테스트 파일 경로가 필요합니다.");
    } else if (scenarioIdFromFile(basename(testPath)) !== id || !testPaths.has(testPath)) {
      reasons.push(`ID와 일치하는 테스트 파일을 찾을 수 없습니다: ${testPath}`);
    }

    issues.push(...reasons.map((reason) => ({ path: doc.path, reason })));
    if (reasons.length === 0 && validRisk) {
      approved.push({
        id,
        title: doc.title,
        status: doc.status,
        basisIds,
        domains: [...new Set(domains)],
        risk,
        docPath: doc.path,
        testPath,
      });
    }
  }

  return { approved, runnableIds: approved.filter(({ testPath }) => testPath !== null).map(({ id }) => id), issues };
};

export const loadScenarioCatalog = (): ScenarioCatalog => {
  const specFiles = readdirSync(SPEC_DIR)
    .filter((name) => name.endsWith(".md"))
    .map((name) => resolve(SPEC_DIR, name));
  const specIds = new Set(
    [...specFiles, resolve(REPO_ROOT, "docs/product/README.md")].flatMap((file) =>
      readSpecIds(readFileSync(file, "utf-8")),
    ),
  );
  const testPaths = new Set(
    readdirSync(resolve(REPO_ROOT, "qa/tests"), { withFileTypes: true })
      .filter((entry) => entry.isFile())
      .map((entry) => `qa/tests/${entry.name}`),
  );
  return buildScenarioCatalog({ sources: readScenarioSources(), specIds, testPaths });
};

export const resolveScenarioSelection = (catalog: ScenarioCatalog, selection: ScenarioSelection): ResolvedSelection => {
  if (selection.scenarioIds.length === 0) return { ok: false, errors: ["실행할 Scenario ID를 하나 이상 지정하세요."] };
  if (new Set(selection.scenarioIds).size !== selection.scenarioIds.length) {
    return { ok: false, errors: ["같은 Scenario ID를 여러 번 지정할 수 없습니다."] };
  }

  const pathsById = new Map(catalog.approved.map(({ id, testPath }) => [id, testPath]));
  const testPaths: string[] = [];
  const errors: string[] = [];
  for (const id of selection.scenarioIds) {
    const testPath = pathsById.get(id);
    if (testPath) testPaths.push(testPath);
    else errors.push(`${id}: 실행할 수 있는 Scenario가 없습니다. 카탈로그의 runnableIds와 issues를 확인하세요.`);
  }
  return errors.length === 0 ? { ok: true, testPaths } : { ok: false, errors };
};
