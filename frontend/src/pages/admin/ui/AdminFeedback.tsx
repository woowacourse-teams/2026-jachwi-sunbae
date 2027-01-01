import { css, cx } from '@emotion/css';
import { useRef, useState } from 'react';

import { describeAdminError } from '@/features/admin/api/adminApi';
import type { FeedbackFilter } from '@/features/admin/api/adminFeedbackApi';
import { fetchAdminFeedback } from '@/features/admin/api/adminFeedbackApi';
import { useAdminQuery } from '@/features/admin/api/useAdminQuery';
import { feedbackLabels } from '@/features/feedback/model/feedback';
import { Button } from '@/shared/ui/button/Button';
import QueryState from '@/shared/ui/query-state/QueryState';

import AdminFeedbackDetail from './AdminFeedbackDetail';
import AdminFeedbackFilters, { emptyFilter } from './AdminFeedbackFilters';
import { formatAdminDate, StatusBadge } from './AdminFeedbackPresentation';

import * as layout from './AdminLayout.styles';

type Props = { adminId: string; pending: boolean; initialId: string | null; onUnauthorized: () => void };

const AdminFeedback = ({ adminId, pending, initialId, onUnauthorized }: Props) => {
  const [filter, setFilter] = useState<FeedbackFilter>({ ...emptyFilter, status: pending ? 'pending' : '' });
  const [page, setPage] = useState(0);
  const [id, setId] = useState(initialId);
  const listTitle = useRef<HTMLHeadingElement>(null);
  const rowTrigger = useRef<HTMLButtonElement | null>(null);
  const query = useAdminQuery(
    ['feedback-list', filter, page],
    async (config, signal) => {
      const result = await fetchAdminFeedback(config, filter, page, signal);
      const last = Math.max(0, Math.ceil(result.total / result.size) - 1);
      return result.page > last ? fetchAdminFeedback(config, filter, last, signal) : result;
    },
    onUnauthorized,
  );

  const apply = (value: FeedbackFilter) => {
    setFilter({ ...value, q: value.q.trim() });
    setPage(0);
    setId(null);
  };

  const shownPage = query.data?.page ?? page;

  const goTo = (next: number) => {
    setPage(next);
    setId(null);
    listTitle.current?.focus();
  };

  return (
    <div className={layout.stack}>
      <h1>의견 관리</h1>
      <AdminFeedbackFilters filter={filter} onApply={apply} />
      <div className={id ? split : layout.stack}>
        <section className={cx(layout.panel, layout.stack, id && hideOnDetail)} aria-labelledby="admin-feedback-list">
          <div className={cx(layout.row, layout.spaceBetween)}>
            <div>
              <h2 ref={listTitle} tabIndex={-1} id="admin-feedback-list">
                접수 의견
              </h2>
              {query.data && (
                <p className={layout.subdued} aria-live="polite">
                  {query.data.items.length > 0
                    ? `${query.data.page * query.data.size + 1}–${query.data.page * query.data.size + query.data.items.length} / `
                    : ''}
                  {query.data.total}건 · 최근 접수순
                </p>
              )}
            </div>
            {query.data && (shownPage > 0 || query.data.total > query.data.size) && (
              <nav className={layout.row} aria-label="의견 페이지">
                <Button variant="neutral" disabled={shownPage === 0} onClick={() => goTo(shownPage - 1)}>
                  이전
                </Button>
                <span className={layout.subdued}>
                  {shownPage + 1} / {Math.max(1, Math.ceil(query.data.total / query.data.size))}
                </span>
                <Button
                  variant="neutral"
                  disabled={(shownPage + 1) * query.data.size >= query.data.total}
                  onClick={() => goTo(shownPage + 1)}
                >
                  다음
                </Button>
              </nav>
            )}
          </div>
          <QueryState
            page={false}
            query={query}
            loadingTitle="의견 목록을 불러오는 중입니다."
            describeError={(error) => ({
              title: '의견 목록을 불러오지 못했습니다.',
              description: describeAdminError(error),
              canRetry: true,
            })}
          >
            {({ items }) =>
              items.length === 0 ? (
                <p className={layout.notice}>조건에 맞는 의견이 없습니다.</p>
              ) : (
                <div className={layout.tableScroll}>
                  <table className={listTable}>
                    <thead>
                      <tr>
                        <th scope="col">내용</th>
                        <th scope="col">상태</th>
                        <th scope="col">접수 (KST)</th>
                      </tr>
                    </thead>
                    <tbody>
                      {items.map((item) => (
                        <tr key={item.id} data-selected={id === item.id || undefined}>
                          <td>
                            <small className={layout.subdued}>{feedbackLabels[item.type]}</small>
                            <button
                              type="button"
                              aria-expanded={id === item.id}
                              className={preview}
                              onClick={(event) => {
                                rowTrigger.current = event.currentTarget;
                                setId(item.id);
                              }}
                            >
                              {item.content}
                            </button>
                            <time className={cx(layout.subdued, compactDate)} dateTime={item.createdAt}>
                              {formatAdminDate(item.createdAt)} KST
                            </time>
                          </td>
                          <td>
                            <StatusBadge status={item.status} />
                          </td>
                          <td>
                            <time dateTime={item.createdAt}>{formatAdminDate(item.createdAt)}</time>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )
            }
          </QueryState>
        </section>
        {id && (
          <AdminFeedbackDetail
            key={id}
            adminId={adminId}
            id={id}
            onUnauthorized={onUnauthorized}
            onClose={() => {
              setId(null);
              requestAnimationFrame(() => {
                (rowTrigger.current?.isConnected ? rowTrigger.current : listTitle.current)?.focus();
              });
            }}
          />
        )}
      </div>
    </div>
  );
};

const split = css`
  display: grid;
  gap: var(--space-md);
  align-items: start;
  grid-template-columns: minmax(0, 1.2fr) minmax(0, 1fr);
  @media (max-width: 62rem) {
    grid-template-columns: minmax(0, 1fr);
  }
`;
const hideOnDetail = css`
  @media (max-width: 62rem) {
    display: none;
  }
`;
const preview = css`
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  word-break: keep-all;
  overflow: hidden;
  overflow-wrap: anywhere;
  width: 100%;
  border: 0;
  padding: 0;
  background: transparent;
  color: var(--color-ink);
  text-align: left;
  font-weight: 700;
  &:hover {
    text-decoration: underline;
  }
`;
const listTable = css`
  table-layout: fixed;
  & th:nth-child(2) {
    width: 6rem;
  }
  & th:nth-child(3) {
    width: 8rem;
  }
  & tr[data-selected] {
    background: color-mix(in srgb, var(--color-brand-blue) 14%, var(--color-surface));
  }
  @media (max-width: 46rem) {
    & :is(th, td):last-child {
      display: none;
    }
  }
`;
const compactDate = css`
  display: none;
  @media (max-width: 46rem) {
    display: block;
  }
`;
export default AdminFeedback;
