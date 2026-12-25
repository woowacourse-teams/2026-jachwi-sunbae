import { basename } from "node:path";

import type { ChangedFile } from "./impact-diff";
import { scenarioIdFromFile } from "./scenario-doc";

export const IMPACT_RULES_VERSION = "git-path-rules-v1";

type Rule = {
  readonly domain: string;
  readonly path: RegExp;
  readonly required: readonly string[];
  readonly related: readonly string[];
  readonly reason: string;
  readonly manual?: true;
};

const RULES: readonly Rule[] = [
  {
    domain: "인증",
    path: /^(?:backend\/src\/main\/java\/com\/jachwisunbae\/(?:auth|member)\/|docs\/product\/specs\/authentication\.md$)/,
    required: ["F03-S01"],
    related: ["F02-S01"],
    reason: "공통 인증과 회원 상태는 소유권 판정 및 로그인 후 매물 저장에 영향을 준다.",
  },
  {
    domain: "브라우저 인증",
    path: /^frontend\/src\/features\/auth\//,
    required: ["F02-S01"],
    related: ["F02-S03", "F06-S01"],
    reason: "브라우저 인증 클라이언트는 매물 등록·주소 저장·체크 상태 변경에서 공통으로 사용한다.",
  },
  {
    domain: "체크리스트",
    path: /^(?:backend\/src\/main\/java\/com\/jachwisunbae\/(?:checklist\/|property\/[^/]+\/[^/]*Checklist)|frontend\/src\/(?:features\/checklist\/|features\/property\/ui\/property-checklist\/|pages\/(?:[^/]*checklist[^/]*\/|property-detail\/ui\/property-checklist-section\/))|docs\/product\/specs\/checklist\.md$)/,
    required: ["F06-S01"],
    related: [],
    reason: "현장 체크 상태 저장과 상세·목록의 진행 현황을 검증한다.",
  },
  {
    domain: "매물 기록 화면",
    path: /^frontend\/src\/pages\/(?:design-records|unified-map)\//,
    required: ["F02-S01"],
    related: ["F02-S02", "F02-S03", "F06-S01"],
    reason: "기록 화면은 등록·주소 선택의 진입점이며 등록 후 목록과 체크 집계를 표시한다.",
  },
  {
    domain: "사진·로드뷰",
    path: /^(?:frontend\/src\/(?:features\/property\/ui\/property-photo[^/]*\/|pages\/property-detail\/ui\/property-(?:hero-photo|roadview)\/)|backend\/src\/main\/java\/com\/jachwisunbae\/photo\/|docs\/product\/specs\/photo\.md$)/,
    required: [],
    related: ["F02-S03"],
    reason: "매물 상세의 위치를 사용하는 흐름을 함께 확인한다. 사진과 로드뷰 자체 판정은 별도 검증이 필요하다.",
    manual: true,
  },
  {
    domain: "매물",
    path: /^(?:backend\/src\/main\/java\/com\/jachwisunbae\/property\/|frontend\/src\/(?:features\/property\/|pages\/property[^/]*\/)|docs\/product\/specs\/property\.md$)/,
    required: ["F02-S01"],
    related: ["F02-S02", "F03-S01"],
    reason: "매물의 생성·재조회와 입력값·접근 권한을 검증한다.",
  },
  {
    domain: "지도·주소",
    path: /^(?:frontend\/src\/(?:features\/map\/|pages\/address-search\/)|backend\/src\/main\/java\/com\/jachwisunbae\/map\/|docs\/product\/specs\/map\.md$)/,
    required: [],
    related: ["F02-S03"],
    reason: "매물 주소의 기본값과 위치 권한을 확인한다. 지도 UI나 공급자 장애의 검증은 별도로 필요하다.",
    manual: true,
  },
  {
    domain: "동네 찾기·시세",
    path: /^(?:backend\/src\/main\/java\/com\/jachwisunbae\/(?:rental|commute|transit)\/|frontend\/src\/(?:features|pages)\/(?:neighborhood[^/]*|commute[^/]*|rental[^/]*)\/|docs\/product\/specs\/(?:commute-area(?:-gtfs)?|rental-transactions)\.md$)/,
    required: [],
    related: [],
    reason: "명세 기반 카탈로그에 동네 탐색·시세 전용 시나리오가 없어 별도 검증이 필요하다.",
    manual: true,
  },
];

const isNonRuntime = (path: string): boolean =>
  (!path.startsWith("docs/product/") && /\.md$/i.test(path)) ||
  /^(?:frontend\/test\/|backend\/src\/test\/|\.github\/(?:ISSUE_TEMPLATE\/|PULL_REQUEST_TEMPLATE\/))/.test(path) ||
  /\.(?:test|spec|stories)\.[cm]?[jt]sx?$/.test(path);

export const selectImpact = (changes: readonly ChangedFile[], scenarioIds: readonly string[]) => {
  const available = new Set(scenarioIds);
  const matches = new Map<Rule, Set<string>>();
  const ignored = new Set<string>();
  const fallback = new Set<string>();
  const required = new Set<string>();
  const related = new Set<string>();
  const missing = new Set<string>();
  const scenarioChanges: { id: string; path: string }[] = [];

  for (const change of changes) {
    for (const path of change.previousPath === undefined ? [change.path] : [change.previousPath, change.path]) {
      const isScenarioPath = /^(?:qa\/docs\/scenarios\/[^/]+\.md|qa\/tests\/[^/]+\.spec\.ts)$/.test(path);
      const id = isScenarioPath ? scenarioIdFromFile(basename(path)) : undefined;
      if (id !== undefined) {
        if (available.has(id)) required.add(id);
        else {
          missing.add(id);
          fallback.add(path);
        }
        scenarioChanges.push({ id, path });
        continue;
      }
      if (isNonRuntime(path)) {
        ignored.add(path);
        continue;
      }
      const rule = RULES.find((candidate) => candidate.path.test(path));
      if (rule === undefined) {
        fallback.add(path);
        continue;
      }
      const paths = matches.get(rule);
      if (paths === undefined) matches.set(rule, new Set([path]));
      else paths.add(path);
    }
  }

  const ruleMatches = [...matches].map(([rule, paths]) => {
    for (const id of rule.required) {
      if (available.has(id)) required.add(id);
      else {
        missing.add(id);
        for (const path of paths) fallback.add(path);
      }
    }
    for (const id of rule.related) {
      if (available.has(id)) related.add(id);
      else missing.add(id);
    }
    return {
      domain: rule.domain,
      paths: [...paths].sort(),
      requiredScenarioIds: rule.required.filter((id) => available.has(id)),
      relatedScenarioIds: rule.related.filter((id) => available.has(id)),
      reason: rule.reason,
      manualReview: rule.manual === true,
    };
  });
  const targeted = new Set([...required, ...related]);
  const selected = fallback.size === 0 ? targeted : available;

  return {
    rulesVersion: IMPACT_RULES_VERSION,
    mode: fallback.size > 0 ? "full" : selected.size > 0 ? "targeted" : "none",
    scenarioIds: [...selected].sort(),
    requiredScenarioIds: [...required].sort(),
    relatedScenarioIds: [...related].filter((id) => !required.has(id)).sort(),
    ruleMatches,
    scenarioChanges,
    fallbackPaths: [...fallback].sort(),
    unavailableScenarioIds: [...missing].sort(),
    ignoredPaths: [...ignored].sort(),
  } as const;
};
