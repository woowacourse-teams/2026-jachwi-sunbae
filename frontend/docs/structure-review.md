# 프론트엔드 구조 리뷰

[프론트엔드 컨벤션](FRONTEND_CONVENTIONS.md)의 의존 방향과 [TypeScript 사용 기준](typescript.md)의 외부 값 검증을 적용한다. 파일 길이와 훅 반환값 개수로 분리를 결정하지 않는다. 같은 사건을 처리하는 주체가 둘이거나 한 곳을 바꿨을 때 다른 곳의 실패 의미가 달라지는지 본다.

## 자동 검사

`frontend`에서 `npm test -- dependencies.test`로 [구조 검사](../test/scripts/dependencies.test.ts)를 실행한다. 전체 테스트에도 포함된다.

- ESLint의 정적 import 제한에 더해 상대 경로와 `@/`를 정규화한다. 재수출과 문자열 리터럴 동적 import, 타입 참조도 `app → pages → features → shared` 방향을 따른다. 예를 들어 기능에서 `import('../../pages/view')`로 페이지를 불러도 실패한다.
- 정적 값 참조를 따라 원점으로 돌아오면 경로를 출력한다. 예를 들어 A가 B의 값을 재수출하고 B가 A를 부수 효과로 가져오면 실패한다. B가 A의 타입만 쓰거나 나중에 동적으로 읽으면 초기화 순환으로 세지 않는다.
- 기능의 `api`와 `model`에서 기능이나 공통 `ui`의 값을 직접 정적으로 가져오거나 재수출하지 않는다. 화면 코드가 데이터 모듈과 함께 실행되는 일을 막는다. 기존 오류 표시 타입을 `import type`으로 참조하는 것은 허용한다. React 훅 자체나 같은 레이어의 모든 참조를 금지하지 않는다.
- 대상은 `src`의 TS와 TSX다. 선언 파일과 `*.stories.tsx`는 제외한다. 현재 별칭과 상대 경로, 파일과 디렉터리 index를 다룬다. 계산된 경로, CommonJS, 다른 별칭, 지연 로딩 시점의 실행 순서까지 판정하지 않는다.

## 변경할 때 묻는 질문

| 질문                                                              | 좋은 예                                                                                                                | 나쁜 예                                                                                               |
| ----------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------- |
| 보호 요청이 본문을 읽는 동안 회원이 바뀌면 누가 폐기하는가?       | 요청 계층이 본문 처리 직후에도 인증 세대를 확인한다. 같은 회원의 토큰 교체는 허용한다.                                 | 응답 헤더가 왔을 때만 검사하거나 토큰 문자열이 바뀔 때마다 정상 응답도 버린다.                        |
| SDK 인증 실패가 이미 준비된 로드뷰에도 전달되는가?                | 기본 SDK의 실패 이벤트에 따라 로드뷰 로더와 화면의 준비 상태를 함께 무효화한다.                                        | 이전에 완료한 Promise나 무기한 캐시의 성공만 믿는다.                                                  |
| 저장에 성공한 뒤 화면 이동만 실패하면 다시 등록하라고 안내하는가? | 훅이 저장 결과와 저장된 ID를 전달한다. 화면은 표시 실패 시 기존 ID로 다시 열게 한다.                                   | 저장과 화면 콜백을 하나의 catch로 감싸 모두 저장 실패로 안내한다.                                     |
| 수정 화면이 실제로 소유하는 필드만 전달하는가?                    | 입력 검증을 마친 편집 필드만 넘기고 API 변환 시 단위를 바꾼다. 빠른 등록의 미정 금액 0은 별도로 테스트한다.            | 화면이 전체 생성 DTO의 기본값까지 만들어 수정 요청에 그대로 펼친다. 잘못된 금액을 0으로 바꿔 보낸다.  |
| 로그인과 푸시의 응답 정책을 같은 것으로 가정했는가?               | 요청 식별과 정리만 공유할 수 있는지 확인한다. 로그인은 nonce와 결과 유니온을, 푸시는 권한과 오류 사유를 각자 검증한다. | 범용 요청 함수가 외부 값을 호출자가 지정한 타입으로 단언하거나 모든 취소와 실패를 같은 예외로 바꾼다. |

## 결함 재현 테스트를 수정할 때

현재 동작을 확인하는 세 경우는 수정 목표와 다르다. 수정하는 변경에서 아래 기대값을 함께 전환하고 정상 대조군을 남긴다.

1. `apiClient.test.ts`에서 다른 회원으로 전환하면 `authentication-ended`와 파서 미호출을 확인한다. 같은 회원이면 계속 성공한다.
2. `naverMapEngine.test.ts`에서 인증 실패 후 로드뷰도 거절되는지 확인한다. 네트워크 전송 실패 뒤 재시도는 계속 가능해야 한다.
3. `useQuickCreateProperty.test.ts`에서 화면 콜백 예외는 저장 실패 콜백을 호출하지 않아야 한다. 실제 저장 거절은 한 번 알린다.

## 전체 경계도

실선 화살표는 왼쪽 파일이 오른쪽 기호를 직접 import하는 관계다. 점선 화살표는 실행 중 호출, 반환, 이벤트를 표시하며 라벨 방향으로 읽는다. 각 그림은 해당 경로만 발췌했다. 설계 의도와 대안의 비용은 현재 코드에서 추론했다. 노드 이름은 파일, 함수 또는 타입을 나타낸다.

```mermaid
flowchart TB
  P[ProtectedRoute] --> A[apiClient]
  U[UnifiedMapPage] --> R[RecordsMapProvider]
  R --> Q[useQuickCreateProperty]
  Q --> M[useCreateProperty]
  E[EditPropertyPage] --> F[PropertyForm]
  E --> T[useUpdateProperty]
  M --> D[propertyApi]
  T --> D
  D --> A
  A --> S[authStore]
  C[MapCanvasSurface] --> H[useNaverMap]
  H --> N[naverMapEngine]
  V[PropertyRoadview] --> W[useNaverRoadview]
  W --> L[useNaverPanoramaSdk]
  L --> N
  B[AccountLinkCard] --> O[startNativeOAuthLink]
  O --> I[requestNativeLogin]
  I --> J[postNativeAppMessage]
  J -. postMessage .-> X[ReactNativeWebView]
  X -. jachwi-auth .-> I
```

### 1. 인증과 동시 요청

```mermaid
flowchart LR
  P[ProtectedRoute] --> H[useAuthentication]
  H --> S[authStore]
  P --> A[authenticate]
  R[apiRequest] -. 보호 요청 .-> E[executeRequest]
  E -. 세션 없음 .-> A
  E -. 만료 .-> F[refreshAuthentication]
  A -. 로그인 Promise 등록 .-> Q[sharePendingAuthentication]
  A -. login .-> K[requestToken]
  F -. refresh .-> K
  K -. 응답 .-> T[acceptTokenResponse]
  F -. 갱신 Promise 등록 .-> Q
  T -. setAuthentication .-> S
  S -. 세대와 토큰 .-> E
  E -. Response .-> D[apiRequestInternal]
  D -. 검증한 data .-> V[parseData]
```

[요청 처리](../src/features/auth/api/apiClient.ts#L322)와 [인증 상태](../src/features/auth/model/authStore.ts#L27)는 수명이 다르다. 클라이언트는 진행 중인 인증 Promise 하나를 공유하고 저장소는 회원과 인증 세대를 보유한다. [보호 화면](../src/app/router/ProtectedRoute.tsx#L21)은 종료 사유를 구독하고 재시도를 시작한다. 요청마다 로그인하면 같은 쿠키를 동시에 바꿀 수 있다. 공유하면 한 요청의 지연도 전파된다.

[동시 요청과 본문 테스트](../test/features/auth/api/apiClient.test.ts#L568)에서 세션 없음과 만료 모두 보호 요청 둘이 인증 한 번을 공유했다. 그러나 apiClient.ts 503행에서 검사한 뒤 601행의 본문 대기 중 회원을 교체하면 624행의 파서가 이전 데이터를 받는다. 실제 화면 노출 여부는 미확인이다. 응답과 세대 검사 함수를 함께 넘기면 파싱 직전에도 검사할 수 있다. 이때 JSON과 Blob 소비 지점이 함께 바뀐다.

### 2. 지도와 로드뷰

```mermaid
flowchart TB
  C[MapCanvasSurface] --> H[useNaverMap]
  H --> E[naverEngine]
  H -. load .-> L[LiveEngine.load]
  L -. SDK 요청 .-> S[loadNaverSdk]
  H -. createMap .-> M[LiveMap]
  V[PropertyRoadview] --> R[useNaverRoadview]
  R --> Q[useNaverPanoramaSdk]
  Q --> P[loadNaverPanorama]
  P -. 기본 SDK 대기 .-> S
  R --> B[mountNaverRoadview]
  S -. 인증 실패 이벤트 .-> H
```

[지도 훅](../src/features/map/hooks/useNaverMap.ts#L200)이 DOM과 지도 인스턴스를 관리한다. [엔진](../src/features/map/lib/naverMapEngine.ts#L170)의 LiveEngine은 컨테이너, 중심, 단계를 받아 LiveMap을 만든다. LiveMap은 NaverMap의 별칭이어서 다른 SDK를 넣으려면 이벤트와 오버레이 사용처도 확인해야 한다. 두 번째 공급자가 없는데 모든 SDK 메서드를 감싸면 유지할 변환만 늘 수 있다.

[로드뷰 훅](../src/features/map/hooks/useNaverPanoramaSdk.ts#L16)은 지연 로딩 결과를 Query에 저장한다. 엔진은 스크립트 Promise를 따로 공유한다. [엔진 테스트](../test/features/map/lib/naverMapEngine.test.ts#L124)에서 전송 오류 뒤 재시도는 성공했지만 인증 실패 뒤 기본 지도만 거절했다. 로드뷰는 91행의 기존 성공을 반환한다. 인증 실패 이벤트로 두 캐시의 준비 상태를 함께 내리려면 구독 해제와 재진입 검증이 추가된다. [마운트 함수](../src/features/map/lib/naverRoadview.ts#L27)는 SDK 부재를 검사하므로 실제 화면 오류까지 단정할 수 없다.

### 3. 매물 등록과 수정

```mermaid
flowchart TB
  R[RecordsMapProvider] --> Q[useQuickCreateProperty]
  Q --> I[toQuickPropertyInput]
  Q --> C[useCreateProperty]
  C --> A[createProperty]
  Q -. propertyId와 MapAddress .-> R
  E[EditPropertyPage] --> F[PropertyForm]
  F -. onSubmit .-> E
  E --> U[useUpdateProperty]
  U --> B[updateProperty]
  A -. POST .-> S[properties API]
  B -. PUT .-> S
```

[빠른 등록 훅](../src/pages/design-records/hooks/useQuickCreateProperty.ts#L19)은 MapAddress를 PropertyInputDto로 바꾸고 생성 요청을 시작한다. [지도 화면](../src/pages/design-records/RecordsMapProvider.tsx#L97)이 임시 위치, 이동과 알림을 맡는다. [등록 테스트](../test/pages/design-records/hooks/useQuickCreateProperty.test.ts)에서 생성 ID 7을 받은 콜백이 예외를 던지면 저장 실패 안내 경로까지 실행된다. 재등록 여부는 확인하지 않았다. 저장 실패와 표시 실패를 분리하면 중복 요청 위험을 줄일 수 있고 별도의 복구 안내가 필요하다.

[수정 폼](../src/features/property/ui/property-form/PropertyForm.tsx#L50)이 입력과 필드 오류를 소유한다. [페이지](../src/pages/edit-property/EditPropertyPage.tsx#L108)는 전체 DTO와 원본 값 중 일곱 필드만 꺼낸다. [변경 훅](../src/features/property/api/usePropertyMutations.ts#L81)이 PropertyDetail과 PropertyChanges를 합쳐 PUT하고 PropertyBasicInfo로 캐시를 갱신한다. 생성 DTO에 필수 필드가 추가되면 수정 폼의 변환기까지 기본값을 정해야 한다. 편집 전용 타입은 이 결합을 줄이지만 변환이 하나 늘어난다. [폼 테스트](../test/features/property/ui/PropertyForm.test.tsx)는 음수, 지수 표기, 빈 값의 제출을 막고 0과 쉼표가 있는 정상 금액의 원화 변환을 확인한다.

### 4. 웹뷰 로그인

```mermaid
flowchart LR
  C[AccountLinkCard] --> O[startNativeOAuthLink]
  O --> R[requestNativeLogin]
  R --> P[postNativeAppMessage]
  P -. requestId와 nonce .-> W[ReactNativeWebView]
  W -. jachwi-auth .-> R
  R -. detail .-> V[parseNativeLoginReply]
  R -. NativeLoginResult .-> O
  O -. 성공한 토큰 .-> A[completeOAuthWithIdToken]
  O -. OAuthNotice .-> C
```

[카드](../src/pages/my/ui/account-link-card/AccountLinkCard.tsx#L141)는 안내를 표시하고 [계정 연결 흐름](../src/features/auth/model/oauthFlow.ts#L202)이 서버 nonce 발급과 토큰 제출을 맡는다. [브리지](../src/features/auth/lib/nativeAuthBridge.ts#L59)가 요청마다 리스너와 타이머를 소유한다. 다른 요청 ID는 무시하고 자기 응답의 nonce가 다르면 실패한다. [역순 응답 테스트](../test/features/auth/lib/nativeAuthBridge.test.ts#L112)에서 한 건만 실패하고 타이머가 모두 정리됐다. 앱에서 실제로 두 로그인을 허용한다는 의미는 아니다. [푸시](../src/shared/lib/native-app/nativePush.ts#L14)는 NativePushError로 거절하므로 공통 Promise 래퍼를 도입하면 취소와 권한 거절의 차이를 복원할 비용이 생긴다.

### 5. 레이어와 화면 타입

```mermaid
flowchart LR
  A[app ProtectedRoute] --> F[features useAuthentication]
  P[pages EditPropertyPage] --> U[features PropertyForm]
  U --> D[features propertyForm]
  D -->|type| T[features PropertyInputDto]
  E[features propertyErrorMessages] -->|type| V[shared QueryErrorView]
  F --> S[features authStore]
  S --> Q[shared queryClient]
```

[오류 변환기](../src/features/property/api/propertyErrorMessages.ts#L2)가 화면의 QueryErrorView 타입을 참조한다. 타입 변경은 전파되지만 런타임에는 UI를 불러오지 않는다. 오류 표시 모델을 별도로 만들면 화면 변경을 격리할 수 있으나 양쪽을 변환해야 한다. [구조 테스트](../test/scripts/dependencies.test.ts)는 이 타입 참조를 허용하고 같은 위치에 화면 값 import를 넣은 예는 거절한다. 상태 구독의 소유자는 authStore이고 공통 queryClient는 캐시를 제공한다. 공통 모듈이 특정 회원 화면을 다시 읽는 방향은 금지한다.
