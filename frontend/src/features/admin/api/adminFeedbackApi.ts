import type { FeedbackEntry, FeedbackStatus, FeedbackType } from '@/features/feedback/model/feedback';
import { isFeedbackStatus, isFeedbackType } from '@/features/feedback/model/feedback';
import {
  readArray,
  readBoolean,
  readInteger,
  readRecord,
  readString,
  readUtcDateTime,
} from '@/shared/api/responseParsers';
import type { PublicConfig } from '@/shared/config/publicConfigTypes';

import { requestAdmin, submitAdmin } from './adminApi';

export type FeedbackFilter = {
  type: FeedbackType | '';
  status: FeedbackStatus | 'pending' | '';
  from: string;
  to: string;
  q: string;
};
export type FeedbackPage = { items: FeedbackEntry[]; total: number; page: number; size: number };
export type FeedbackReview = {
  adminId: string;
  previousStatus: FeedbackStatus;
  nextStatus: FeedbackStatus;
  noteChanged: boolean;
  changedAt: string;
};
export type FeedbackDetail = {
  feedback: FeedbackEntry;
  note: string;
  version: number;
  history: FeedbackReview[];
  historyTruncated: boolean;
};
export type FeedbackChange = { status: FeedbackStatus; note: string; version: number; expectedAdminId: string };

export const parseFeedbackEntry = (value: unknown): FeedbackEntry => {
  const data = readRecord(value);
  const { type, status } = data;
  if (!isFeedbackType(type) || !isFeedbackStatus(status)) throw new Error('의견 분류 또는 상태 오류');
  return {
    id: readString(data, 'id'),
    type,
    status,
    content: readString(data, 'content'),
    createdAt: readUtcDateTime(data, 'createdAt'),
  };
};

const parsePage = (value: unknown): FeedbackPage => {
  const data = readRecord(value);
  return {
    items: readArray(data, 'items').map(parseFeedbackEntry),
    total: readInteger(data, 'total'),
    page: readInteger(data, 'page'),
    size: readInteger(data, 'size', 1),
  };
};

const parseDetail = (value: unknown): FeedbackDetail => {
  const data = readRecord(value);
  return {
    feedback: parseFeedbackEntry(data.feedback),
    note: readString(data, 'note', { allowEmpty: true }),
    version: readInteger(data, 'version'),
    history: readArray(data, 'history').map((value) => {
      const review = readRecord(value);
      const { previousStatus, nextStatus } = review;
      if (!isFeedbackStatus(previousStatus) || !isFeedbackStatus(nextStatus)) throw new Error('처리 상태 오류');
      return {
        adminId: readString(review, 'adminId'),
        previousStatus,
        nextStatus,
        noteChanged: readBoolean(review, 'noteChanged'),
        changedAt: readUtcDateTime(review, 'changedAt'),
      };
    }),
    historyTruncated: readBoolean(data, 'historyTruncated'),
  };
};

const feedbackPath = (id: string) => `/api/admin/feedbacks/${encodeURIComponent(id)}`;

export const fetchAdminFeedback = (config: PublicConfig, filter: FeedbackFilter, page: number, signal: AbortSignal) => {
  const params = new URLSearchParams({ page: String(page) });
  if (filter.type) params.set('type', filter.type);
  if (filter.status === 'pending') params.set('pending', 'true');
  else if (filter.status) params.set('status', filter.status);
  if (filter.from) params.set('from', filter.from);
  if (filter.to) params.set('to', filter.to);
  return filter.q
    ? requestAdmin(config, `/api/admin/feedbacks/search?${params}`, parsePage, {
        signal,
        method: 'POST',
        body: { query: filter.q },
      })
    : requestAdmin(config, `/api/admin/feedbacks?${params}`, parsePage, { signal });
};

export const fetchAdminFeedbackDetail = (config: PublicConfig, id: string, signal: AbortSignal) =>
  requestAdmin(config, feedbackPath(id), parseDetail, { signal });

export const saveAdminFeedback = (config: PublicConfig, id: string, change: FeedbackChange, signal: AbortSignal) =>
  submitAdmin(config, feedbackPath(id), { method: 'PATCH', body: change, signal });
