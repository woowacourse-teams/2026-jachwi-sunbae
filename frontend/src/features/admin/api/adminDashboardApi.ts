import type { FeedbackStatus, FeedbackType } from '@/features/feedback/model/feedback';
import { isFeedbackStatus, isFeedbackType } from '@/features/feedback/model/feedback';
import {
  readArray,
  readBoolean,
  readInteger,
  readNullableInteger,
  readRecord,
  readString,
  readUtcDateTime,
} from '@/shared/api/responseParsers';
import type { PublicConfig } from '@/shared/config/publicConfigTypes';

import type { AdminSummary } from './adminApi';
import { parseAdminSummary, requestAdmin } from './adminApi';

export const analyticsDays = [7, 30, 90] as const;
export type AnalyticsDays = (typeof analyticsDays)[number];
type DailyCreation = { day: string; newAccounts: number; newRecords: number };
type DailyVisitors = { day: string; visitors: number | null };
type PendingFeedback = { id: string; type: FeedbackType; status: FeedbackStatus; preview: string; createdAt: string };

export type DashboardData = {
  fetchedAt: string;
  from: string;
  to: string;
  summary: AdminSummary;
  daily: DailyCreation[];
  receivedFeedback: number;
  pendingFeedback: number;
  recentPending: PendingFeedback[];
};
export type TrafficData = {
  fetchedAt: string;
  collected: boolean;
  visitors: number;
  converted: number;
  mapVisitors: number;
  searches: number;
  areaSelections: number;
  routeViews: number;
  daily: DailyVisitors[];
};

const day = (record: Record<string, unknown>, key: string): string => {
  const value = readString(record, key);
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) throw new Error('집계 날짜 오류');
  return value;
};

const parseDashboard = (value: unknown): DashboardData => {
  const data = readRecord(value);
  return {
    fetchedAt: readUtcDateTime(data, 'fetchedAt'),
    from: day(data, 'from'),
    to: day(data, 'to'),
    summary: parseAdminSummary(data.summary),
    daily: readArray(data, 'daily').map((row) => {
      const entry = readRecord(row);
      return {
        day: day(entry, 'day'),
        newAccounts: readInteger(entry, 'newAccounts'),
        newRecords: readInteger(entry, 'newRecords'),
      };
    }),
    receivedFeedback: readInteger(data, 'receivedFeedback'),
    pendingFeedback: readInteger(data, 'pendingFeedback'),
    recentPending: readArray(data, 'recentPending').map((row) => {
      const entry = readRecord(row);
      if (!isFeedbackType(entry.type) || !isFeedbackStatus(entry.status)) throw new Error('미처리 의견 분류 오류');
      return {
        id: readString(entry, 'id'),
        type: entry.type,
        status: entry.status,
        preview: readString(entry, 'preview'),
        createdAt: readUtcDateTime(entry, 'createdAt'),
      };
    }),
  };
};

const parseTraffic = (value: unknown): TrafficData => {
  const data = readRecord(value);
  return {
    fetchedAt: readUtcDateTime(data, 'fetchedAt'),
    collected: readBoolean(data, 'collected'),
    visitors: readInteger(data, 'visitors'),
    converted: readInteger(data, 'converted'),
    mapVisitors: readInteger(data, 'mapVisitors'),
    searches: readInteger(data, 'searches'),
    areaSelections: readInteger(data, 'areaSelections'),
    routeViews: readInteger(data, 'routeViews'),
    daily: readArray(data, 'daily').map((row) => {
      const entry = readRecord(row);
      return { day: day(entry, 'day'), visitors: readNullableInteger(entry, 'visitors') };
    }),
  };
};

export const fetchAdminDashboard = (config: PublicConfig, days: AnalyticsDays, signal: AbortSignal) =>
  requestAdmin(config, `/api/admin/dashboard?days=${days}`, parseDashboard, { signal });
export const fetchAdminTraffic = (config: PublicConfig, days: AnalyticsDays, signal: AbortSignal) =>
  requestAdmin(config, `/api/admin/dashboard/traffic?days=${days}`, parseTraffic, { signal });
