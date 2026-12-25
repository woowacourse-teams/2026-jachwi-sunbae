import { type APIRequestContext, expect, type Page } from '@playwright/test';

import { isApiResponse } from './api';

export type QaMember = {
  runId: string;
  /** QA 결과에서만 사용하는 회원 이름표. 실제 인증에는 사용하지 않는다. */
  nickname: string;
  memberId: number;
  /** 로그인을 시작한 시각. 수동 실행과 같은 기준으로 소요 시간을 잰다. */
  startedAt: Date;
  /** 프론트엔드가 호출하는 API 서버 주소. 예: https://dev-api.jachwi-sunbae.kr */
  apiOrigin: string;
  /** API를 직접 호출할 때 쓰는 인증 토큰. Evidence와 result.json에 남기지 않는다. */
  accessToken: string;
};

/** 화면 없이 API로 시작한 회원. 한 Run에서 다른 회원이 필요할 때 쓴다. */
export type ApiMember = {
  /** QA 결과에서만 사용하는 회원 이름표. 실제 인증에는 사용하지 않는다. */
  nickname: string;
  memberId: number;
  /** Evidence와 result.json에 남기지 않는다. */
  accessToken: string;
};

type LoginData = { accessToken: string; newMember: boolean; memberId: number };

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

const parseLoginData = (body: unknown): LoginData => {
  if (
    !isRecord(body) ||
    !isRecord(body.data) ||
    typeof body.data.accessToken !== 'string' ||
    body.data.accessToken.length === 0 ||
    typeof body.data.newMember !== 'boolean' ||
    !isRecord(body.data.member) ||
    typeof body.data.member.memberId !== 'number' ||
    !Number.isSafeInteger(body.data.member.memberId) ||
    body.data.member.memberId <= 0
  ) {
    throw new Error('익명 로그인 응답에서 회원 ID, Access Token, newMember를 확인할 수 없습니다.');
  }

  return {
    accessToken: body.data.accessToken,
    newMember: body.data.newMember,
    memberId: body.data.member.memberId,
  };
};

/**
 * 홈을 열어 익명 인증을 시작한다(F01). `qa-{runId}`는 결과용 이름표다.
 * 로그인 응답의 `newMember`로 다른 실행의 회원과 섞이지 않았는지 확인한다.
 */
export const startAsNewMember = async (page: Page, runId: string): Promise<QaMember> => {
  const nickname = `qa-${runId}`;
  const startedAt = new Date();

  const [loginResponse] = await Promise.all([
    page.waitForResponse(isApiResponse('POST', '/api/auth/login')),
    page.goto('/'),
  ]);

  expect(loginResponse.ok(), `익명 로그인 응답이 실패했습니다: ${loginResponse.status()}`).toBe(true);
  const data = parseLoginData(await loginResponse.json());
  expect(data.newMember, `${nickname}이 새로 생성된 회원이 아닙니다. 다른 실행의 기록과 섞일 수 있습니다.`).toBe(true);

  return {
    runId,
    nickname,
    memberId: data.memberId,
    startedAt,
    apiOrigin: new URL(loginResponse.url()).origin,
    accessToken: data.accessToken,
  };
};

/**
 * 요청 본문 없이 익명 로그인 API로 시작한다(F01). 화면을 쓰지 않는 두 번째 회원을 준비할 때 쓴다.
 * 로그인 응답의 `newMember`로 다른 실행의 회원과 섞이지 않았는지 확인한다.
 */
export const startApiMember = async (
  request: APIRequestContext,
  apiOrigin: string,
  nickname: string,
): Promise<ApiMember> => {
  const response = await request.post(`${apiOrigin}/api/auth/login`);
  expect(response.ok(), `익명 로그인 응답이 실패했습니다: ${response.status()}`).toBe(true);
  const data = parseLoginData(await response.json());
  expect(data.newMember, `${nickname}이 새로 생성된 회원이 아닙니다. 다른 실행의 기록과 섞일 수 있습니다.`).toBe(true);
  return { nickname, memberId: data.memberId, accessToken: data.accessToken };
};
