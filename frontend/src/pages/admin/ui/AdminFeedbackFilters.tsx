import { css, cx } from '@emotion/css';
import { useState } from 'react';

import type { FeedbackFilter } from '@/features/admin/api/adminFeedbackApi';
import type { FeedbackType } from '@/features/feedback/model/feedback';
import { feedbackLabels, isFeedbackStatus, STATUS_LABELS } from '@/features/feedback/model/feedback';
import { Button } from '@/shared/ui/button/Button';
import TextField from '@/shared/ui/text-field/TextField';

import * as layout from './AdminLayout.styles';

export const emptyFilter: FeedbackFilter = { type: '', status: '', from: '', to: '', q: '' };
const categories: readonly FeedbackType[] = ['BUG', 'INCONVENIENCE', 'SUGGESTION', 'OTHER'];

type Props = { filter: FeedbackFilter; onApply: (filter: FeedbackFilter) => void };
const AdminFeedbackFilters = ({ filter, onApply }: Props) => {
  const [draft, setDraft] = useState(filter);
  const [filterError, setFilterError] = useState('');
  const apply = (value: FeedbackFilter) => {
    if (value.from && value.to && value.from > value.to) {
      setFilterError('종료일은 시작일과 같거나 이후여야 합니다.');
      return;
    }
    setFilterError('');
    setDraft(value);
    onApply(value);
  };

  return (
    <form
      className={cx(layout.panel, layout.stack)}
      aria-label="의견 필터"
      onSubmit={(event) => {
        event.preventDefault();
        apply(draft);
      }}
    >
      <div className={layout.row} role="group" aria-label="의견 카테고리">
        <span className={layout.subdued}>카테고리</span>
        {(['', ...categories] as const).map((type) => (
          <Button
            key={type}
            variant="neutral"
            className={layout.selected}
            aria-pressed={filter.type === type}
            onClick={() => apply({ ...draft, type })}
          >
            {type ? feedbackLabels[type] : '전체'}
          </Button>
        ))}
      </div>
      <div className={filters}>
        <label className={layout.field}>
          상태
          <select
            value={draft.status}
            onChange={(event) => {
              const { value } = event.target;
              if (value === '' || value === 'pending' || isFeedbackStatus(value)) setDraft({ ...draft, status: value });
            }}
          >
            <option value="">전체 상태</option>
            <option value="pending">미처리</option>
            {Object.entries(STATUS_LABELS).map(([key, label]) => (
              <option key={key} value={key}>
                {label}
              </option>
            ))}
          </select>
        </label>
        <TextField
          label="접수 시작일 (KST)"
          type="date"
          max="9998-12-31"
          value={draft.from}
          onChange={(event) => setDraft({ ...draft, from: event.target.value })}
        />
        <TextField
          label="접수 종료일 (KST)"
          type="date"
          max="9998-12-31"
          value={draft.to}
          onChange={(event) => setDraft({ ...draft, to: event.target.value })}
        />
        <TextField
          fieldClassName={searchField}
          label="의견 내용"
          placeholder="의견 내용 검색"
          maxLength={100}
          value={draft.q}
          onChange={(event) => setDraft({ ...draft, q: event.target.value })}
        />
        <div className={layout.row}>
          <Button variant="soft" type="submit">
            검색
          </Button>
          <Button variant="neutral" onClick={() => apply(emptyFilter)}>
            초기화
          </Button>
        </div>
      </div>
      {filterError && (
        <p className={layout.notice} role="alert">
          {filterError}
        </p>
      )}
    </form>
  );
};

const filters = css`
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 0.55rem;
  align-items: end;
  @media (max-width: 47rem) {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  @media (max-width: 23.5rem) {
    grid-template-columns: minmax(0, 1fr);
  }
`;
const searchField = css`
  grid-column: span 2;
  @media (max-width: 23.5rem) {
    grid-column: auto;
  }
`;
export default AdminFeedbackFilters;
