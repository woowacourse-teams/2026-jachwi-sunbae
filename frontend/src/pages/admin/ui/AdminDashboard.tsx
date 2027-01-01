import { css, cx } from '@emotion/css';
import { useState } from 'react';

import { AdminApiError, describeAdminError } from '@/features/admin/api/adminApi';
import type { AnalyticsDays } from '@/features/admin/api/adminDashboardApi';
import { analyticsDays, fetchAdminDashboard, fetchAdminTraffic } from '@/features/admin/api/adminDashboardApi';
import { useAdminQuery } from '@/features/admin/api/useAdminQuery';
import { Button } from '@/shared/ui/button/Button';
import QueryState from '@/shared/ui/query-state/QueryState';

import AdminDashboardCharts from './AdminDashboardCharts';
import { formatAdminDate, StatusBadge } from './AdminFeedbackPresentation';
import { formatCount, Metric, metricGrid } from './AdminMetrics';

import * as layout from './AdminLayout.styles';

type Props = { onUnauthorized: () => void; onOpenFeedback: (id: string | null) => void };
const countText = (value: number, unit: string) => `${formatCount(value)}${unit}`;

const AdminDashboard = ({ onUnauthorized, onOpenFeedback }: Props) => {
  const [days, setDays] = useState<AnalyticsDays>(30);
  const db = useAdminQuery(
    ['dashboard', days],
    (config, signal) => fetchAdminDashboard(config, days, signal),
    onUnauthorized,
  );
  const analytics = useAdminQuery(
    ['traffic', days],
    (config, signal) => fetchAdminTraffic(config, days, signal),
    onUnauthorized,
  );
  const dbData = db.isError ? undefined : db.data;
  const collected = !analytics.isError && analytics.data?.collected === true;
  const traffic = collected ? analytics.data : undefined;
  const trafficStatus = analytics.isError
    ? '조회 실패'
    : analytics.isPending
      ? '조회 중'
      : collected
        ? '기간 고유'
        : '수집 미확인';
  const missingKey =
    analytics.error instanceof AdminApiError && analytics.error.code === 'ADMIN_POSTHOG_NOT_CONFIGURED';
  const trafficNotice = missingKey
    ? '서버의 PostHog 조회 설정이 필요합니다.'
    : analytics.isError
      ? 'PostHog 행동 데이터를 조회하지 못했습니다.'
      : analytics.isPending
        ? 'PostHog 행동 데이터를 조회하는 중입니다.'
        : '선택 기간의 PostHog 수집을 확인할 수 없습니다.';
  const from = dbData?.from ?? traffic?.daily[0]?.day;
  const to = dbData?.to ?? traffic?.daily.at(-1)?.day;
  const conversion = !traffic
    ? '—'
    : traffic.visitors === 0
      ? '계산 불가'
      : `${((traffic.converted / traffic.visitors) * 100).toFixed(1)}%`;

  return (
    <div className={layout.stack}>
      <header className={cx(layout.row, layout.spaceBetween)}>
        <div>
          <h1>대시보드</h1>
          <p className={layout.subdued}>완료된 기간 · KST · 오늘 제외</p>
        </div>
        <div className={layout.row}>
          <div className={layout.row} role="group" aria-label="조회 기간">
            {analyticsDays.map((value) => (
              <Button
                key={value}
                variant="neutral"
                className={layout.selected}
                aria-pressed={days === value}
                onClick={() => setDays(value)}
              >
                {value}일
              </Button>
            ))}
          </div>
          <Button
            variant="secondary"
            isLoading={db.isRefetching || analytics.isRefetching}
            onClick={() => {
              void db.refetch();
              void analytics.refetch();
            }}
          >
            새로고침
          </Button>
        </div>
      </header>
      <div className={layout.row}>
        {dbData && <small className={layout.subdued}>DB · {formatAdminDate(dbData.fetchedAt)} KST</small>}
        {analytics.data && (
          <small className={layout.subdued}>PostHog · {formatAdminDate(analytics.data.fetchedAt)} KST</small>
        )}
      </div>
      {analytics.isError && (
        <div className={cx(layout.panel, layout.row, layout.spaceBetween)} role="status">
          <p>{trafficNotice}</p>
          {!missingKey && (
            <Button variant="secondary" onClick={() => void analytics.refetch()}>
              PostHog 다시 조회
            </Button>
          )}
        </div>
      )}
      <QueryState
        page={false}
        query={db}
        loadingTitle="DB 대시보드 지표 조회 중"
        describeError={(error) => ({
          title: 'DB 대시보드를 불러오지 못했습니다.',
          description: describeAdminError(error),
          canRetry: true,
        })}
      >
        {(data) => (
          <section className={layout.stack} aria-label="현재 현황">
            <h2>현재 현황</h2>
            <div className={metricGrid}>
              <Metric label="활성 계정" value={countText(data.summary.activeAccounts, '개')} context="익명 계정 포함" />
              <Metric
                label="활성 방 기록"
                value={countText(data.summary.activeProperties, '건')}
                context="활성 계정 소유 기록"
              />
              <Metric
                label="미처리 의견"
                value={countText(data.pendingFeedback, '건')}
                context="접수 + 검토 중"
                accent
              />
            </div>
          </section>
        )}
      </QueryState>
      <section className={layout.stack} aria-label="기간 지표">
        <div className={cx(layout.row, layout.spaceBetween)}>
          <h2>기간 지표</h2>
          {from && to && (
            <small className={layout.subdued}>
              {from} ~ {to} KST
            </small>
          )}
        </div>
        <div className={metricGrid}>
          <Metric
            label="고유 방문자"
            value={traffic ? countText(traffic.visitors, '명') : '—'}
            context={`PostHog · ${trafficStatus}`}
          />
          <Metric
            label="신규 계정"
            value={
              dbData
                ? countText(
                    dbData.daily.reduce((sum, day) => sum + day.newAccounts, 0),
                    '건',
                  )
                : '—'
            }
            context="DB · 보존된 생성 기록"
          />
          <Metric
            label="신규 방 기록"
            value={
              dbData
                ? countText(
                    dbData.daily.reduce((sum, day) => sum + day.newRecords, 0),
                    '건',
                  )
                : '—'
            }
            context="DB · 보존된 생성 기록"
          />
          <Metric
            label="방 기록 전환율"
            value={conversion}
            context={
              traffic
                ? `${formatCount(traffic.converted)}명 / ${formatCount(traffic.visitors)}명`
                : `PostHog · ${trafficStatus}`
            }
          />
          <Metric
            label="접수 의견"
            value={dbData ? countText(dbData.receivedFeedback, '건') : '—'}
            context="DB · 선택 기간의 접수"
          />
        </div>
      </section>
      <AdminDashboardCharts
        creations={dbData?.daily}
        traffic={traffic}
        databaseError={db.isError}
        trafficNotice={trafficNotice}
      />
      {dbData && (
        <section className={cx(layout.panel, layout.stack)} aria-label="최근 미처리 의견">
          <div className={cx(layout.row, layout.spaceBetween)}>
            <h2>최근 미처리 의견</h2>
            <Button variant="secondary" onClick={() => onOpenFeedback(null)}>
              전체 미처리 보기
            </Button>
          </div>
          {dbData.recentPending.length === 0 ? (
            <p className={layout.notice}>현재 미처리 의견이 없습니다.</p>
          ) : (
            <ul className={recent}>
              {dbData.recentPending.map((opinion) => (
                <li key={opinion.id}>
                  <button
                    className={cx(layout.row, layout.spaceBetween)}
                    type="button"
                    onClick={() => onOpenFeedback(opinion.id)}
                  >
                    <span>{opinion.preview}</span>
                    <StatusBadge status={opinion.status} />
                  </button>
                </li>
              ))}
            </ul>
          )}
        </section>
      )}
    </div>
  );
};

const recent = css`
  list-style: none;
  & button {
    width: 100%;
    text-align: left;
    padding: 0.5rem 0;
    border: 0;
    border-top: 1px solid var(--color-border);
    background: transparent;
    color: var(--color-ink);
  }
  & button > span:first-child {
    flex: 1;
    min-width: 0;
    overflow-wrap: anywhere;
  }
  & button:hover > span:first-child {
    text-decoration: underline;
  }
`;
export default AdminDashboard;
