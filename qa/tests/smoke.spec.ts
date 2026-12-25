import { callApi, parseApiCall } from '../src/api';
import { expect, test } from '../src/fixtures';

// 실행 환경 점검용이다. 제품 동작 판정은 Scenario 테스트가 한다.
test('새 익명 회원으로 시작하면 자신의 빈 매물 목록을 조회할 수 있다', async ({ member, request }) => {
  const call = await callApi(request, 'GET', `${member.apiOrigin}/api/properties`, { token: member.accessToken });
  expect(call.status).toBe(200);
  expect(parseApiCall<{ data: { totalCount: number } }>(call)?.data?.totalCount).toBe(0);
  expect(member.nickname).toMatch(/^qa-\d{6}-\d{6}$/);
});
