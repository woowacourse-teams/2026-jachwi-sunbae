import { css, cx } from '@emotion/css';
import { useQueryClient } from '@tanstack/react-query';
import { useCallback, useState } from 'react';

import { AdminApiError, describeAdminError, isAdminUnauthorized } from '@/features/admin/api/adminApi';
import type { FeedbackDetail } from '@/features/admin/api/adminFeedbackApi';
import { fetchAdminFeedbackDetail, saveAdminFeedback } from '@/features/admin/api/adminFeedbackApi';
import { useAdminQuery } from '@/features/admin/api/useAdminQuery';
import type { FeedbackStatus } from '@/features/feedback/model/feedback';
import { feedbackLabels, isFeedbackStatus, STATUS_LABELS } from '@/features/feedback/model/feedback';
import { usePublicConfig } from '@/shared/config/PublicConfigContext';
import useAbortableRequest from '@/shared/lib/hooks/useAbortableRequest';
import { Button } from '@/shared/ui/button/Button';
import QueryState from '@/shared/ui/query-state/QueryState';
import TextAreaField from '@/shared/ui/text-field/TextAreaField';

import { formatAdminDate, StatusBadge } from './AdminFeedbackPresentation';

import * as layout from './AdminLayout.styles';

const allowed: Record<FeedbackStatus, readonly FeedbackStatus[]> = {
  NEW: ['NEW', 'IN_REVIEW', 'CLOSED'],
  IN_REVIEW: ['IN_REVIEW', 'CLOSED'],
  CLOSED: ['CLOSED', 'IN_REVIEW'],
};

type FormProps = {
  detail: FeedbackDetail;
  adminId: string;
  onEdit: () => void;
  onUnauthorized: () => void;
  onSaved: () => Promise<void>;
  onReload: () => Promise<void>;
};

const ReviewForm = ({ detail, adminId, onEdit, onUnauthorized, onSaved, onReload }: FormProps) => {
  const config = usePublicConfig();
  const [status, setStatus] = useState(detail.feedback.status);
  const [note, setNote] = useState(detail.note);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const pending = useAbortableRequest();
  const conflict = error instanceof AdminApiError && error.code === 'FEEDBACK_REVIEW_CONFLICT';
  const disappeared = error instanceof AdminApiError && error.status === 404;
  const changed = status !== detail.feedback.status || note.trim() !== detail.note;

  const save = async () => {
    if (pending.current || conflict || disappeared || !changed) return;
    onEdit();
    const controller = new AbortController();
    pending.current = controller;
    setSaving(true);
    setError(null);
    try {
      await saveAdminFeedback(
        config,
        detail.feedback.id,
        { status, note, version: detail.version, expectedAdminId: adminId },
        controller.signal,
      );
      if (!controller.signal.aborted) await onSaved();
    } catch (failure) {
      if (!controller.signal.aborted) {
        if (isAdminUnauthorized(failure)) onUnauthorized();
        else setError(failure);
      }
    } finally {
      pending.current = null;
      if (!controller.signal.aborted) setSaving(false);
    }
  };
  const message = conflict
    ? '다른 관리자가 먼저 수정했습니다. 최신 내용을 확인해 주세요.'
    : disappeared
      ? '이 의견은 더 이상 조회하거나 처리할 수 없습니다.'
      : error
        ? '변경을 확인하지 못했습니다. 최신 내용을 확인하거나 다시 저장해 주세요.'
        : null;

  return (
    <form
      className={layout.stack}
      onSubmit={(event) => {
        event.preventDefault();
        void save();
      }}
    >
      <h3>의견 처리</h3>
      <label className={layout.field}>
        처리 상태
        <select
          value={status}
          disabled={saving || disappeared}
          onChange={(event) => {
            if (isFeedbackStatus(event.target.value)) {
              onEdit();
              setStatus(event.target.value);
            }
          }}
        >
          {allowed[detail.feedback.status].map((value) => (
            <option key={value} value={value}>
              {STATUS_LABELS[value]}
            </option>
          ))}
        </select>
      </label>
      <TextAreaField
        label="관리자 내부 메모"
        variant="box"
        maxLength={1000}
        rows={4}
        value={note}
        disabled={saving || disappeared}
        onChange={(event) => {
          onEdit();
          setNote(event.target.value);
        }}
      />
      {message && (
        <p className={layout.notice} role="alert">
          {message}
        </p>
      )}
      <div className={layout.row}>
        <Button
          variant="soft"
          type="submit"
          disabled={conflict || disappeared || !changed}
          isLoading={saving}
          loadingLabel="저장 중…"
        >
          변경사항 저장
        </Button>
        {error != null && (
          <Button variant="secondary" disabled={saving} onClick={() => void onReload()}>
            최신 내용 확인
          </Button>
        )}
      </div>
    </form>
  );
};

type DetailProps = { adminId: string; id: string; onClose: () => void; onUnauthorized: () => void };

const AdminFeedbackDetail = ({ adminId, id, onClose, onUnauthorized }: DetailProps) => {
  const cache = useQueryClient();
  const [notice, setNotice] = useState('');
  const focusClose = useCallback((button: HTMLButtonElement | null) => {
    if (!button) return;
    if (window.matchMedia('(max-width: 62rem)').matches) {
      button.closest('aside')?.scrollIntoView({ block: 'start' });
      button.focus({ preventScroll: true });
    } else button.focus();
  }, []);
  const detail = useAdminQuery(
    ['feedback-detail', id],
    (config, signal) => fetchAdminFeedbackDetail(config, id, signal),
    onUnauthorized,
  );

  const refresh = async (saved: boolean) => {
    const [result] = await Promise.all([
      detail.refetch(),
      cache.invalidateQueries({ queryKey: ['admin', 'feedback-list'] }),
      cache.invalidateQueries({ queryKey: ['admin', 'dashboard'] }),
    ]);
    if (result.isSuccess) setNotice(saved ? '변경사항을 저장했습니다.' : '최신 내용을 불러왔습니다.');
    else if (saved) setNotice('변경사항을 저장했습니다. 최신 내용을 불러오지 못했습니다.');
  };

  return (
    <aside className={cx(layout.panel, layout.stack)} aria-labelledby="admin-feedback-detail-title">
      <header className={cx(layout.row, layout.spaceBetween)}>
        <h2 id="admin-feedback-detail-title">의견 상세</h2>
        <Button variant="text" ref={focusClose} onClick={onClose}>
          상세 닫기
        </Button>
      </header>
      {notice && (
        <p className={layout.notice} role="status">
          {notice}
        </p>
      )}
      <QueryState
        page={false}
        query={detail}
        loadingTitle="의견 원문을 불러오는 중입니다."
        describeError={(error) => ({
          title:
            error instanceof AdminApiError && error.status === 404
              ? '조회할 수 없는 의견입니다.'
              : '의견을 불러오지 못했습니다.',
          description: error instanceof AdminApiError && error.status === 404 ? undefined : describeAdminError(error),
          canRetry: !(error instanceof AdminApiError && error.status === 404),
        })}
      >
        {(data) => (
          <div className={layout.stack}>
            <div className={layout.row}>
              <StatusBadge status={data.feedback.status} />
              <small className={layout.subdued}>
                {feedbackLabels[data.feedback.type]} · {formatAdminDate(data.feedback.createdAt)} KST
              </small>
            </div>
            <h3>의견 원문</h3>
            <p className={cx(layout.notice, original)}>{data.feedback.content}</p>
            <ReviewForm
              key={data.version}
              detail={data}
              adminId={adminId}
              onEdit={() => setNotice('')}
              onUnauthorized={onUnauthorized}
              onSaved={() => refresh(true)}
              onReload={() => refresh(false)}
            />
            <h3>처리 이력</h3>
            {data.history.length === 0 ? (
              <p className={layout.subdued}>처리 이력이 없습니다.</p>
            ) : (
              <ul className={history}>
                {data.history.map((event, index) => (
                  <li key={`${event.changedAt}-${index}`}>
                    {event.previousStatus !== event.nextStatus && (
                      <strong>
                        {STATUS_LABELS[event.previousStatus]} → {STATUS_LABELS[event.nextStatus]}{' '}
                      </strong>
                    )}
                    {event.noteChanged && <span>내부 메모 변경</span>}
                    <small className={layout.subdued}>
                      {event.adminId} · {formatAdminDate(event.changedAt)} KST
                    </small>
                  </li>
                ))}
              </ul>
            )}
            {data.historyTruncated && <p className={layout.subdued}>최근 처리 이력 100건을 표시합니다.</p>}
          </div>
        )}
      </QueryState>
    </aside>
  );
};

const original = css`
  white-space: pre-wrap;
  overflow-wrap: anywhere;
`;
const history = css`
  list-style: none;
  & li {
    padding: 0.48rem 0;
    border-top: 1px solid var(--color-border);
  }
  & small {
    display: block;
  }
`;
export default AdminFeedbackDetail;
