import { apiRequest } from '@/features/auth/api/apiClient';
import type { PublicConfig } from '@/shared/config/publicConfigTypes';
import { FEEDBACK_API_PATH } from '@/shared/lib/analytics/feedbackPrivacy';

import { type FeedbackEntry, type FeedbackType, isFeedbackStatus, isFeedbackType } from '../model/feedback';

const parseEntry = (entry: unknown): FeedbackEntry => {
  if (
    typeof entry !== 'object' ||
    entry === null ||
    !('id' in entry) ||
    typeof entry.id !== 'string' ||
    !('type' in entry) ||
    !isFeedbackType(entry.type) ||
    !('status' in entry) ||
    !isFeedbackStatus(entry.status) ||
    !('content' in entry) ||
    typeof entry.content !== 'string' ||
    !('createdAt' in entry) ||
    typeof entry.createdAt !== 'string' ||
    !Number.isFinite(Date.parse(entry.createdAt))
  ) {
    throw new Error('의견 목록을 읽을 수 없어요.');
  }
  return { id: entry.id, type: entry.type, status: entry.status, content: entry.content, createdAt: entry.createdAt };
};

export const fetchMyFeedback = (config: PublicConfig, memberId: number, page: number, signal: AbortSignal) =>
  apiRequest({
    config,
    path: `${FEEDBACK_API_PATH}?page=${page}`,
    expectedMemberId: memberId,
    signal,
    reportUnexpectedError: false,
    parseData: (value) => {
      if (!Array.isArray(value)) throw new Error('의견 목록을 읽을 수 없어요.');
      return value.map(parseEntry);
    },
  });

export const submitFeedback = (
  config: PublicConfig,
  memberId: number,
  request: { submissionId: string; type: FeedbackType; content: string },
) =>
  apiRequest({
    config,
    path: FEEDBACK_API_PATH,
    method: 'POST',
    expectedMemberId: memberId,
    body: request,
    reportUnexpectedError: false,
    parseData: (value) => {
      if (value !== request.submissionId) throw new Error('의견 접수를 확인할 수 없어요.');
      return request.submissionId;
    },
  });
