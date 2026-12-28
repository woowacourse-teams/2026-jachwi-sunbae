import { apiRequest } from '@/features/auth/api/apiClient';
import type { PublicConfig } from '@/shared/config/publicConfigTypes';
import { FEEDBACK_API_PATH } from '@/shared/lib/analytics/feedbackPrivacy';

import type { FeedbackSubmission } from '../model/feedback';

const parseFeedbackReceipt = (value: unknown) => {
  if (
    typeof value !== 'object' ||
    value === null ||
    !('feedbackId' in value) ||
    typeof value.feedbackId !== 'number' ||
    !Number.isSafeInteger(value.feedbackId) ||
    value.feedbackId < 1 ||
    !('receivedAt' in value) ||
    typeof value.receivedAt !== 'string' ||
    !Number.isFinite(Date.parse(value.receivedAt))
  )
    throw new Error('의견 접수 응답 형식이 올바르지 않습니다.');

  return { feedbackId: value.feedbackId, receivedAt: value.receivedAt };
};

export const submitFeedback = (
  config: PublicConfig,
  memberId: number,
  { submissionId, type, content, screenshots }: FeedbackSubmission,
  signal: AbortSignal,
) => {
  const formData = new FormData();
  formData.append(
    'feedback',
    new Blob([JSON.stringify({ submissionId, type, content })], { type: 'application/json' }),
  );
  for (const file of screenshots) formData.append('screenshots', file);

  return apiRequest({
    config,
    path: FEEDBACK_API_PATH,
    method: 'POST',
    expectedMemberId: memberId,
    formData,
    signal,
    reportUnexpectedError: false,
    parseData: parseFeedbackReceipt,
  });
};
