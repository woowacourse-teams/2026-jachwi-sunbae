# Git 변경 기반 QA 대상 선정

## 실행 후보 미리보기

저장소 루트에서 실행한다.

```bash
cd qa
npm run --silent impact:select -- <base> <head>
```

`impact:select`는 두 커밋을 직접 비교한다. PR 전체 변경을 보려면 PR의 merge base와 head를 넘긴다. 이름 변경·복사는 변경 전후 경로를, 삭제는 이전 경로를 규칙에 적용한다. 실행 후보는 현재 체크아웃의 검증된 카탈로그에서 고르고 JSON으로 출력한다.

- `scenarioIds`는 실행 후보이며 `requiredScenarioIds`는 규칙이 필수로 분류한 ID다.
- `ruleMatches`는 도메인, 관련 파일, 선정 이유를 담는다. 카탈로그로 확인할 수 없는 동작은 `manualReview`로 표시한다.
- 분류할 수 없는 런타임 파일이나 카탈로그에 없는 필수 ID가 있으면 전체 카탈로그를 제안한다. 이때 `mode`는 `full`이고 `fallbackPaths`에 이유가 된 경로를 표시한다.

미리보기는 Git과 로컬 카탈로그만 읽는다. 선택한 후보를 실행하려면 [Scenario ID로 실행하는 방법](../README.md#scenario-id로-선정하고-실행하기)을 따른다.

## 규칙 검증과 데이터셋 평가

`qa`에서 실행한다.

```bash
npm run test:impact
npm run --silent impact:evaluate -- <확정 입력 JSON> <확정 라벨 JSON> [calibration|holdout|all]
```

`impact:evaluate`는 고정한 과거 커밋과 당시 카탈로그로 선정 결과를 만든 뒤, 같은 버전의 승인 라벨로 채점한다. 평가 결과는 보정군과 최종 평가군의 필수 Recall, 선정 Precision, 중요 시나리오 누락을 집계한다. 각 사례의 Git Diff 수집 시간과 규칙 선정 시간도 따로 기록한다.
