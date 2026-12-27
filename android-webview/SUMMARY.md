# 안드로이드 웹뷰 시나리오 장기 요약 (운영)

`.github/workflows/android-webview-calibration.yml`이 실행마다 다시 만든다. 손으로 고치지 않는다. 원자료는 `history.jsonl`이다.
최근 30개 기록을 새것부터 보인다. 표시: 재실행(직전과 같은 커밋), 조건 바뀜(직전과 웹뷰, 기기, 회선, 목, 시나리오 버전 중 하나가 다름), 표본 부족(성공 3회 미만).

## 빈 캐시 첫 방문: 첫 목록 카드 (cold)

| 날짜(UTC) | 커밋 | 웹뷰 | 시나리오 | 성공 | 중앙값 | 범위 | 받은 바이트 | 표시 | 실행 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-12-27 19:29 | `3a87a23f` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 3.59초 | 3.58초~4.94초 | 1135KB | 재실행 | [52158285748-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/52158285748/attempts/1) |
| 2026-12-20 19:14 | `3a87a23f` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 3.83초 | 3.60초~4.93초 | 1135KB | 재실행 | [50666276293-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/50666276293/attempts/1) |
| 2026-12-14 05:34 | `3a87a23f` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 3.27초 | 2.97초~4.11초 | 1135KB | - | [49218889797-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/49218889797/attempts/1) |
| 2026-12-06 22:28 | `747c0106` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 3.97초 | 2.70초~4.12초 | 1135KB | - | [47708138632-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/47708138632/attempts/1) |
| 2026-11-29 22:13 | `be8d5443` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 3.13초 | 2.95초~3.39초 | 1135KB | - | [46315026777-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/46315026777/attempts/1) |

## 같은 캐시로 재방문: 첫 목록 카드 (warm)

| 날짜(UTC) | 커밋 | 웹뷰 | 시나리오 | 성공 | 중앙값 | 범위 | 받은 바이트 | 표시 | 실행 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-12-27 19:29 | `3a87a23f` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 3.27초 | 2.90초~3.98초 | 9KB | 재실행 | [52158285748-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/52158285748/attempts/1) |
| 2026-12-20 19:14 | `3a87a23f` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 3.55초 | 3.21초~3.86초 | 9KB | 재실행 | [50666276293-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/50666276293/attempts/1) |
| 2026-12-14 05:34 | `3a87a23f` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 3.18초 | 2.90초~3.29초 | 9KB | - | [49218889797-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/49218889797/attempts/1) |
| 2026-12-06 22:28 | `747c0106` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 3.07초 | 2.45초~3.23초 | 9KB | - | [47708138632-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/47708138632/attempts/1) |
| 2026-11-29 22:13 | `be8d5443` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 2.42초 | 2.08초~2.49초 | 9KB | - | [46315026777-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/46315026777/attempts/1) |

## 방 등록: "추가"를 누르고 새 방 항목이 보이기까지 (register)

| 날짜(UTC) | 커밋 | 웹뷰 | 시나리오 | 성공 | 중앙값 | 범위 | 받은 바이트 | 표시 | 실행 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-12-27 19:29 | `3a87a23f` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 0.99초 | 0.98초~1.01초 | 1475KB | 재실행 | [52158285748-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/52158285748/attempts/1) |
| 2026-12-20 19:14 | `3a87a23f` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 0.98초 | 0.97초~0.99초 | 1475KB | 재실행 | [50666276293-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/50666276293/attempts/1) |
| 2026-12-14 05:34 | `3a87a23f` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 0.98초 | 0.97초~0.99초 | 1475KB | - | [49218889797-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/49218889797/attempts/1) |
| 2026-12-06 22:28 | `747c0106` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 0.97초 | 0.97초~1.00초 | 1414KB | - | [47708138632-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/47708138632/attempts/1) |
| 2026-11-29 22:13 | `be8d5443` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 0.97초 | 0.96초~0.98초 | 1475KB | - | [46315026777-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/46315026777/attempts/1) |

## 위치 응답 지연 뒤 방 등록: "현재 위치로 이동"부터 새 방 항목까지(위치 3초 지연) (geo-slow)

| 날짜(UTC) | 커밋 | 웹뷰 | 시나리오 | 성공 | 중앙값 | 범위 | 받은 바이트 | 표시 | 실행 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-12-27 19:29 | `3a87a23f` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 4.68초 | 4.63초~4.72초 | 1475KB | 재실행 | [52158285748-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/52158285748/attempts/1) |
| 2026-12-20 19:14 | `3a87a23f` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 4.72초 | 4.71초~4.77초 | 1475KB | 재실행 | [50666276293-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/50666276293/attempts/1) |
| 2026-12-14 05:34 | `3a87a23f` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 4.63초 | 4.58초~4.75초 | 1475KB | - | [49218889797-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/49218889797/attempts/1) |
| 2026-12-06 22:28 | `747c0106` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 4.63초 | 4.58초~4.71초 | 1475KB | - | [47708138632-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/47708138632/attempts/1) |
| 2026-11-29 22:13 | `be8d5443` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 4.65초 | 4.60초~4.66초 | 1475KB | - | [46315026777-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/46315026777/attempts/1) |

## 위치 거부 뒤 방 등록: 거부 알림, 주소 검색 선택, 권한을 켜고 다시 등록 (denied)

| 날짜(UTC) | 커밋 | 웹뷰 | 시나리오 | 성공 | 중앙값 | 범위 | 받은 바이트 | 표시 | 실행 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-12-27 19:29 | `3a87a23f` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 1.70초 | 1.69초~1.75초 | 1503KB | 재실행 | [52158285748-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/52158285748/attempts/1) |
| 2026-12-20 19:14 | `3a87a23f` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 1.68초 | 1.66초~1.70초 | 1503KB | 재실행 | [50666276293-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/50666276293/attempts/1) |
| 2026-12-14 05:34 | `3a87a23f` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 1.62초 | 1.61초~1.66초 | 1503KB | - | [49218889797-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/49218889797/attempts/1) |
| 2026-12-06 22:28 | `747c0106` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 1.63초 | 1.60초~1.67초 | 1503KB | - | [47708138632-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/47708138632/attempts/1) |
| 2026-11-29 22:13 | `be8d5443` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 1.58초 | 1.56초~1.60초 | 1503KB | - | [46315026777-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/46315026777/attempts/1) |

## 저장 실패 뒤 초기화: 실패 알림까지, 목 상태 그대로인지, 다시 눌러 등록 (fail-reset)

| 날짜(UTC) | 커밋 | 웹뷰 | 시나리오 | 성공 | 중앙값 | 범위 | 받은 바이트 | 표시 | 실행 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-12-27 19:29 | `3a87a23f` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 0.64초 | 0.63초~0.65초 | 1475KB | 재실행 | [52158285748-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/52158285748/attempts/1) |
| 2026-12-20 19:14 | `3a87a23f` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 0.64초 | 0.63초~0.64초 | 1475KB | 재실행 | [50666276293-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/50666276293/attempts/1) |
| 2026-12-14 05:34 | `3a87a23f` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 0.64초 | 0.63초~0.64초 | 1475KB | - | [49218889797-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/49218889797/attempts/1) |
| 2026-12-06 22:28 | `747c0106` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 0.63초 | 0.63초~0.65초 | 1475KB | - | [47708138632-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/47708138632/attempts/1) |
| 2026-11-29 22:13 | `be8d5443` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 0.63초 | 0.62초~0.64초 | 1475KB | - | [46315026777-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/46315026777/attempts/1) |

## 실제 지도: 홈 지도 보기에서 SDK 준비와 우리 오버레이가 붙기까지 (real-map-overlay)

| 날짜(UTC) | 커밋 | 웹뷰 | 시나리오 | 성공 | 중앙값 | 범위 | 받은 바이트 | 표시 | 실행 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-12-06 22:28 | `747c0106` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 4.53초 | 4.02초~4.78초 | 1474KB | - | [47708138632-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/47708138632/attempts/1) |
| 2026-11-29 22:13 | `be8d5443` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 3.47초 | 3.31초~3.76초 | 1472KB | - | [46315026777-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/46315026777/attempts/1) |

## 실제 지도: 위치 거부 뒤 주소로 고른 자리를 지도에서 눌러 등록 (real-denied-pick)

| 날짜(UTC) | 커밋 | 웹뷰 | 시나리오 | 성공 | 중앙값 | 범위 | 받은 바이트 | 표시 | 실행 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 2026-12-06 22:28 | `747c0106` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 1.36초 | 1.14초~1.39초 | 3597KB | - | [47708138632-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/47708138632/attempts/1) |
| 2026-11-29 22:13 | `be8d5443` | com.google.android.webview, 124.0.6367.219 | v1 | 5/5 | 1.29초 | 1.18초~1.34초 | 2960KB | - | [46315026777-1](https://github.com/woowacourse-teams/2026-jachwi-sunbae/actions/runs/46315026777/attempts/1) |
