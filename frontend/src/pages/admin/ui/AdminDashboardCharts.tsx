import { css, cx } from '@emotion/css';
import { useState } from 'react';

import type { DashboardData, TrafficData } from '@/features/admin/api/adminDashboardApi';
import { Button } from '@/shared/ui/button/Button';

import { formatCount } from './AdminMetrics';
import AdminTrendChart from './AdminTrendChart';

import * as layout from './AdminLayout.styles';

type ChartMetric = 'visitors' | 'newAccounts' | 'newRecords';
const chartOptions: readonly { key: ChartMetric; label: string }[] = [
  { key: 'visitors', label: '방문자' },
  { key: 'newAccounts', label: '신규 계정' },
  { key: 'newRecords', label: '신규 방 기록' },
];

type Props = {
  creations?: DashboardData['daily'];
  traffic?: TrafficData;
  databaseError: boolean;
  trafficNotice: string;
};
const AdminDashboardCharts = ({ creations, traffic, databaseError, trafficNotice }: Props) => {
  const [chart, setChart] = useState<ChartMetric>('visitors');
  const daily =
    chart === 'visitors'
      ? traffic?.daily.map(({ day, visitors }) => ({ day, count: visitors }))
      : creations?.map((entry) => ({ day: entry.day, count: entry[chart] }));
  const chartNotice =
    chart === 'visitors' ? trafficNotice : databaseError ? 'DB 집계에 실패했습니다.' : 'DB 집계를 기다리는 중입니다.';
  return (
    <div className={split}>
      <section className={cx(layout.panel, layout.stack)} aria-label="일별 추이">
        <div className={cx(layout.row, layout.spaceBetween)}>
          <h2>일별 추이</h2>
          <div className={layout.row} role="group" aria-label="추이 지표">
            {chartOptions.map(({ key, label }) => (
              <Button
                key={key}
                variant="neutral"
                className={layout.selected}
                aria-pressed={chart === key}
                onClick={() => setChart(key)}
              >
                {label}
              </Button>
            ))}
          </div>
        </div>
        {daily ? (
          <AdminTrendChart
            name={chartOptions.find(({ key }) => key === chart)?.label ?? '일별 추이'}
            points={daily}
            unit={chart === 'visitors' ? '명' : '건'}
          />
        ) : (
          <p className={layout.notice}>{chartNotice}</p>
        )}
      </section>
      <section className={cx(layout.panel, layout.stack)} aria-label="동네 탐색">
        <div className={cx(layout.row, layout.spaceBetween)}>
          <h2>동네 탐색</h2>
          <small className={layout.subdued}>PostHog · 기간 고유</small>
        </div>
        {traffic ? <Exploration traffic={traffic} /> : <p className={layout.notice}>{trafficNotice}</p>}
      </section>
    </div>
  );
};

const Exploration = ({ traffic }: { traffic: TrafficData }) => {
  const stages = [
    { label: '지도 진입', count: traffic.mapVisitors },
    { label: '검색 실행', count: traffic.searches },
    { label: '동네 선택', count: traffic.areaSelections },
    { label: '경로 확인', count: traffic.routeViews },
  ];
  const max = Math.max(1, ...stages.map(({ count }) => count));
  return (
    <dl className={layout.stack}>
      {stages.map(({ label, count }) => (
        <div key={label}>
          <div className={cx(layout.row, layout.spaceBetween)}>
            <dt>{label}</dt>
            <dd>{formatCount(count)}명</dd>
          </div>
          <progress className={bar} value={count} max={max} aria-hidden="true" />
        </div>
      ))}
    </dl>
  );
};
const split = css`
  display: grid;
  grid-template-columns: minmax(0, 1.55fr) minmax(0, 1fr);
  gap: var(--space-sm);
  align-items: start;
  @media (max-width: 65rem) {
    grid-template-columns: minmax(0, 1fr);
  }
`;
const bar = css`
  display: block;
  width: 100%;
  height: 0.45rem;
  margin-top: 0.3rem;
  accent-color: var(--color-brand-blue-ink);
`;
export default AdminDashboardCharts;
