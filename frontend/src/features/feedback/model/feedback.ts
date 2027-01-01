export const feedbackLabels = {
  BUG: '오류 신고',
  INCONVENIENCE: '불편 사항',
  SUGGESTION: '기능 제안',
  OTHER: '기타',
} as const;

export const STATUS_LABELS = {
  NEW: '접수',
  IN_REVIEW: '검토 중',
  CLOSED: '처리 완료',
} as const;

export type FeedbackType = keyof typeof feedbackLabels;
export type FeedbackStatus = keyof typeof STATUS_LABELS;

export const isFeedbackType = (value: unknown): value is FeedbackType =>
  typeof value === 'string' && Object.hasOwnProperty.call(feedbackLabels, value);

export const isFeedbackStatus = (value: unknown): value is FeedbackStatus =>
  typeof value === 'string' && Object.hasOwnProperty.call(STATUS_LABELS, value);

export type FeedbackEntry = {
  id: string;
  type: FeedbackType;
  status: FeedbackStatus;
  content: string;
  createdAt: string;
};
