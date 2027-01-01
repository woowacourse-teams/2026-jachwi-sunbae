import { readArray, readInteger, readRecord, readString, readUtcDateTime } from '@/shared/api/responseParsers';
import type { PublicConfig } from '@/shared/config/publicConfigTypes';

export type AdminSummary = { activeAccounts: number; newAccountsToday: number; activeProperties: number };
export type AdminMember = { memberId: number; createdAt: string; activeProperties: number; activePhotos: number };
export type AdminSession = { adminId: string; expiresAt: string; idleExpiresAt: string };
export type AdminCredentials = { adminId: string; code: string };

export class AdminApiError extends Error {
  constructor(
    readonly status: number | null,
    readonly code?: string,
  ) {
    super('관리자 요청을 처리하지 못했습니다.');
    this.name = 'AdminApiError';
  }
}

type AdminRequest = { signal?: AbortSignal; method?: 'GET' | 'POST' | 'PATCH' | 'DELETE'; body?: object };

const send = async (config: PublicConfig, path: string, { signal, method = 'GET', body }: AdminRequest) => {
  let response: Response;
  try {
    response = await fetch(new URL(path, new URL(config.apiBaseUrl).origin), {
      headers: body
        ? { Accept: 'application/json', 'Content-Type': 'application/json' }
        : { Accept: 'application/json' },
      credentials: 'include',
      method,
      body: body ? JSON.stringify(body) : undefined,
      cache: 'no-store',
      signal: signal ? AbortSignal.any([signal, AbortSignal.timeout(20_000)]) : AbortSignal.timeout(20_000),
    });
  } catch (error) {
    if (error instanceof Error && error.name === 'AbortError') throw error;
    throw new AdminApiError(null);
  }
  if (!response.ok) {
    let code: string | undefined;
    try {
      const body: unknown = await response.json();
      const value = readString(readRecord(body), 'code');
      if (/^(?:ADMIN|FEEDBACK)_[A-Z_]{1,50}$/.test(value)) code = value;
    } catch (error) {
      if (error instanceof Error && error.name === 'AbortError') throw error;
    }
    throw new AdminApiError(response.status, code);
  }
  return response;
};

// 관리자 호출을 회원 인증 및 PostHog 수집 경로와 분리한다.
export async function requestAdmin<T>(
  config: PublicConfig,
  path: string,
  parse: (data: unknown) => T,
  request: AdminRequest = {},
): Promise<T> {
  const response = await send(config, path, request);
  try {
    const raw: unknown = await response.json();
    const envelope = readRecord(raw);
    if (envelope.code !== 'SUCCESS') throw new AdminApiError(response.status);
    return parse(envelope.data);
  } catch (error) {
    if (error instanceof Error && error.name === 'AbortError') throw error;
    throw new AdminApiError(response.status);
  }
}

export const submitAdmin = async (config: PublicConfig, path: string, request: AdminRequest) => {
  const response = await send(config, path, request);
  if (response.status !== 204) throw new AdminApiError(response.status);
};

export const parseAdminSummary = (raw: unknown): AdminSummary => {
  const data = readRecord(raw);
  return {
    activeAccounts: readInteger(data, 'activeAccounts'),
    newAccountsToday: readInteger(data, 'newAccountsToday'),
    activeProperties: readInteger(data, 'activeProperties'),
  };
};

const parseMembers = (raw: unknown): AdminMember[] =>
  readArray({ rows: raw }, 'rows').map((row) => {
    const data = readRecord(row);
    return {
      memberId: readInteger(data, 'memberId', 1),
      createdAt: readUtcDateTime(data, 'createdAt'),
      activeProperties: readInteger(data, 'activeProperties'),
      activePhotos: readInteger(data, 'activePhotos'),
    };
  });

const parseSession = (raw: unknown): AdminSession => {
  const data = readRecord(raw);
  return {
    adminId: readString(data, 'adminId'),
    expiresAt: readUtcDateTime(data, 'expiresAt'),
    idleExpiresAt: readUtcDateTime(data, 'idleExpiresAt'),
  };
};

export const fetchAdminSummary = (config: PublicConfig, signal?: AbortSignal) =>
  requestAdmin(config, '/api/admin/summary', parseAdminSummary, { signal });
export const fetchAdminMembers = (config: PublicConfig, signal?: AbortSignal) =>
  requestAdmin(config, '/api/admin/members', parseMembers, { signal });
export const fetchAdminSession = (config: PublicConfig, signal: AbortSignal) =>
  requestAdmin(config, '/api/admin/sessions/current', parseSession, { signal });
export const createAdminSession = (config: PublicConfig, credentials: AdminCredentials, signal: AbortSignal) =>
  requestAdmin(config, '/api/admin/sessions', parseSession, { method: 'POST', body: credentials, signal });
export const deleteAdminSession = (config: PublicConfig, signal: AbortSignal) =>
  submitAdmin(config, '/api/admin/sessions/current', { method: 'DELETE', signal });

export const isAdminUnauthorized = (error: unknown): boolean => error instanceof AdminApiError && error.status === 401;
export const describeAdminError = (error: unknown): string =>
  isAdminUnauthorized(error)
    ? '관리자 세션이 종료되었습니다. 다시 접속해 주세요.'
    : '관리자 정보를 불러오지 못했습니다. 연결을 확인하고 다시 시도해 주세요.';
