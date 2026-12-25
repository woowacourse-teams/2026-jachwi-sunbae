import { readdirSync, readFileSync } from 'node:fs';
import { relative, resolve } from 'node:path';

// Scenario 문서(Markdown)에서 상태와 Expected 표를 직접 읽는다.
// 기대 결과를 코드에 다시 적지 않아서, 문서를 고치면 실행 결과에도 그대로 반영된다.
const SCENARIO_DIR = resolve(__dirname, '../docs/scenarios');
const REPOSITORY_ROOT = resolve(__dirname, '../..');

export type ScenarioExpected = {
  id: string;
  text: string;
  basis: string;
  judgedBy: string;
};

export type ScenarioEvidence = {
  id: string;
  text: string;
  targets: string[];
};

export type ScenarioDoc = {
  id: string;
  title: string;
  status: string;
  /** 머리 표의 근거 명세 ID */
  basis: string;
  execution: string;
  domains: string;
  risk: string;
  /** 저장소 루트 기준 경로 */
  path: string;
  markdown: string;
  expected: ScenarioExpected[];
  requiredEvidence: ScenarioEvidence[];
};

export type ScenarioSource = {
  readonly path: string;
  readonly markdown: string;
};

export const scenarioIdFromFile = (name: string): string | undefined =>
  /^(F\d{2}-S\d{2})-.+\.(?:md|spec\.ts)$/.exec(name)?.[1];

export const isApprovedScenarioStatus = (status: string): status is '승인' | '자동화' =>
  status === '승인' || status === '자동화';

const scenarioFiles = (): string[] =>
  readdirSync(SCENARIO_DIR).filter((name) => name.endsWith('.md') && name !== 'README.md');

const readScenario = (name: string): ScenarioSource => {
  const filePath = resolve(SCENARIO_DIR, name);
  return {
    path: relative(REPOSITORY_ROOT, filePath),
    markdown: readFileSync(filePath, 'utf-8'),
  };
};

export const readScenarioSources = (): ScenarioSource[] => scenarioFiles().map(readScenario);

/** `## 제목` 아래 첫 Markdown 표의 본문 행을 셀 배열로 읽는다. 머리글과 구분선은 제외한다. */
const readTable = (markdown: string, heading: string | null): string[][] => {
  const lines = markdown.split('\n');
  const start = heading === null ? 0 : lines.findIndex((line) => line.trim() === `## ${heading}`);
  if (start < 0) return [];

  const rows: string[][] = [];
  for (const line of lines.slice(start + 1)) {
    if (line.startsWith('## ')) break;
    if (!line.trim().startsWith('|')) {
      if (rows.length > 0) break;
      continue;
    }
    rows.push(
      line
        .trim()
        .replace(/^\||\|$/g, '')
        .split('|')
        .map((cell) => cell.trim()),
    );
  }
  return rows.slice(2);
};

/**
 * `qa/docs/scenarios/`의 Scenario 문서를 읽는다.
 * Expected와 Required Evidence를 코드에 다시 적지 않고 문서에서 가져와 문서와 실행 결과가 어긋나지 않게 한다.
 */
export const loadScenario = (scenarioId: string): ScenarioDoc => {
  const [fileName, duplicate] = scenarioFiles().filter((name) => scenarioIdFromFile(name) === scenarioId);
  if (fileName === undefined) {
    throw new Error(`${scenarioId} Scenario 문서를 ${SCENARIO_DIR}에서 찾지 못했습니다.`);
  }
  if (duplicate !== undefined) {
    throw new Error(`${scenarioId} Scenario 문서의 ID가 중복됩니다.`);
  }
  return parseScenarioDoc(scenarioId, readScenario(fileName));
};

export const parseScenarioDoc = (scenarioId: string, { path, markdown }: ScenarioSource): ScenarioDoc => {
  const title = markdown.split('\n')[0].replace(/^#\s+/, '');
  const meta = Object.fromEntries(readTable(markdown, null).map(([key, value]) => [key, value]));
  const selection = Object.fromEntries(readTable(markdown, '선정 메타데이터').map(([key, value]) => [key, value]));

  return {
    id: scenarioId,
    title,
    status: meta['상태'] ?? '',
    basis: meta['근거'] ?? '',
    execution: meta['실행 방식'] ?? '',
    domains: selection['도메인'] ?? '',
    risk: selection['위험도'] ?? '',
    path,
    markdown,
    expected: readTable(markdown, 'Expected').map(([id, text, basis, judgedBy]) => ({ id, text, basis, judgedBy })),
    requiredEvidence: readTable(markdown, 'Required Evidence').map(([id, text, targets]) => ({
      id,
      text,
      targets: targets.split(',').map((target) => target.trim()),
    })),
  };
};

/** `qa/docs/scenarios/`의 모든 Scenario 문서를 ID 순서로 읽는다. */
export const listScenarios = (): ScenarioDoc[] =>
  scenarioFiles()
    .map(scenarioIdFromFile)
    .filter((id): id is string => id !== undefined)
    .sort()
    .map(loadScenario);
