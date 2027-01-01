import {
  readArray,
  readNullableInteger,
  readNullableString,
  readRecord,
  readString,
  readUtcDateTime,
} from '@/shared/api/responseParsers';
import type { PublicConfig } from '@/shared/config/publicConfigTypes';

import { AdminApiError, describeAdminError, requestAdmin } from './adminApi';

export type AdminLogFilters = {
  environment: 'dev' | 'prod';
  period: '1h' | '24h' | '7d';
  status: 'all' | '4xx' | '5xx';
};
export type AdminLogSearch = AdminLogFilters & { requestId?: string };
export type AdminLogEntry = {
  timestamp: string | null;
  requestId: string | null;
  httpMethod: string | null;
  path: string | null;
  memberId: number | null;
  status: number | null;
  durationMs: number | null;
  message: string | null;
  errorType: string | null;
  exceptionType: string | null;
  errorMessage: string | null;
  stackTrace: string | null;
};
export type AdminLogQuery = {
  queryId: string;
  status: 'Scheduled' | 'Running' | 'Complete';
  startTime: string;
  endTime: string;
  logs: AdminLogEntry[] | null;
};

const parseLogEntry = (raw: unknown): AdminLogEntry => {
  const record = readRecord(raw);
  return {
    timestamp: readNullableString(record, 'timestamp'),
    requestId: readNullableString(record, 'requestId'),
    httpMethod: readNullableString(record, 'httpMethod'),
    path: readNullableString(record, 'path'),
    memberId: readNullableInteger(record, 'memberId', 1),
    status: readNullableInteger(record, 'status'),
    durationMs: readNullableInteger(record, 'durationMs'),
    message: readNullableString(record, 'message', { allowEmpty: true }),
    errorType: readNullableString(record, 'errorType'),
    exceptionType: readNullableString(record, 'exceptionType'),
    errorMessage: readNullableString(record, 'errorMessage', { allowEmpty: true }),
    stackTrace: readNullableString(record, 'stackTrace', { allowEmpty: true }),
  };
};

const parseLogQuery = (raw: unknown): AdminLogQuery => {
  const data = readRecord(raw);
  const { status } = data;
  if (status !== 'Scheduled' && status !== 'Running' && status !== 'Complete') throw new Error('조회 상태 오류');
  return {
    queryId: readString(data, 'queryId'),
    status,
    startTime: readUtcDateTime(data, 'startTime'),
    endTime: readUtcDateTime(data, 'endTime'),
    logs: data.logs === null ? null : readArray(data, 'logs').map(parseLogEntry),
  };
};

export const createAdminLogQuery = (config: PublicConfig, search: AdminLogSearch, signal: AbortSignal) =>
  requestAdmin(config, `/api/admin/log-queries?${new URLSearchParams(search)}`, parseLogQuery, {
    signal,
    method: 'POST',
  });
export const fetchAdminLogQuery = (config: PublicConfig, queryId: string, signal: AbortSignal) =>
  requestAdmin(config, `/api/admin/log-queries/${encodeURIComponent(queryId)}`, parseLogQuery, { signal });

const errorMessages: Record<string, string> = {
  ADMIN_LOG_INPUT_INVALID: '조회 조건과 요청 ID를 확인해 주세요.',
  ADMIN_LOG_QUERY_NOT_FOUND: '조회가 만료되었거나 서버가 재시작되었습니다. 다시 조회해 주세요.',
  ADMIN_LOG_QUERY_LIMIT: '조회가 많습니다. 잠시 후 다시 시도해 주세요.',
  ADMIN_LOG_ACCESS_DENIED: 'CloudWatch 조회 권한이 없습니다. 서버 IAM Role을 확인해 주세요.',
  ADMIN_LOG_GROUP_NOT_FOUND: '선택한 환경의 CloudWatch 로그 그룹을 찾을 수 없습니다.',
  ADMIN_LOG_UNAVAILABLE: 'CloudWatch에 연결하지 못했습니다. 잠시 후 다시 조회해 주세요.',
  ADMIN_LOG_QUERY_FAILED: 'CloudWatch 조회에 실패했습니다. 기간을 줄여 다시 조회해 주세요.',
  ADMIN_LOG_QUERY_CANCELLED: 'CloudWatch 조회가 취소되었습니다. 다시 조회해 주세요.',
  ADMIN_LOG_QUERY_TIMEOUT: '로그 조회 제한 시간을 초과했습니다. 기간을 줄여 다시 조회해 주세요.',
};
export const describeAdminLogError = (error: unknown): string =>
  (error instanceof AdminApiError && error.code ? errorMessages[error.code] : undefined) ?? describeAdminError(error);

export const formatAdminLogTime = (value: string | null): string => {
  if (value === null || Number.isNaN(Date.parse(value))) return '기록 없음';
  return new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', dateStyle: 'medium', timeStyle: 'medium' }).format(
    new Date(value),
  );
};
