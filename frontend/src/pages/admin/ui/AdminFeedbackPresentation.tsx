import { css, cx } from '@emotion/css';

import type { FeedbackStatus } from '@/features/feedback/model/feedback';
import { STATUS_LABELS } from '@/features/feedback/model/feedback';

const dateTime = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul',
  dateStyle: 'medium',
  timeStyle: 'short',
});

export const formatAdminDate = (value: string) => dateTime.format(new Date(value));

export const StatusBadge = ({ status }: { status: FeedbackStatus }) => (
  <span className={cx(badge, tone[status])}>{STATUS_LABELS[status]}</span>
);

const badge = css`
  display: inline-block;
  border-radius: 999px;
  padding: 0.18rem 0.48rem;
  white-space: nowrap;
  font-size: 0.73rem;
  font-weight: 700;
`;
const tone = {
  NEW: css`
    background: color-mix(in srgb, var(--color-brand-yellow) 22%, var(--color-surface));
    color: var(--color-ink);
  `,
  IN_REVIEW: css`
    background: var(--color-memo-like);
    color: var(--color-memo-like-ink);
  `,
  CLOSED: css`
    background: var(--color-surface-muted);
    color: var(--color-ink-soft);
  `,
};
