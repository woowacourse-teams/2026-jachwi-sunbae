import { css, cx } from '@emotion/css';

import { formatCount } from './AdminMetrics';

import * as layout from './AdminLayout.styles';

type Point = { day: string; count: number | null };
type Props = { name: string; points: Point[]; unit: string };

const AdminTrendChart = ({ name, points, unit }: Props) => {
  if (!points.some(({ count }) => count !== null))
    return <p className={layout.notice}>선택 기간의 수집을 확인할 수 없습니다.</p>;
  const maximum = Math.max(2, ...points.map(({ count }) => count ?? 0));
  const axisMax = Math.ceil(maximum / 2) * 2;
  let previousAvailable = false;
  const segments = points.map(({ count }, index) => {
    if (count === null) {
      previousAvailable = false;
      return '';
    }
    const x = (index * 298) / Math.max(1, points.length - 1) + 1;
    const y = 116 - (count / axisMax) * 114;
    const segment = `${previousAvailable ? 'L' : 'M'}${x.toFixed(2)},${y.toFixed(2)}`;
    previousAvailable = true;
    return segment;
  });
  const first = points[0];
  const midpoint = points[Math.floor(points.length / 2)];
  const last = points.at(-1);
  return (
    <>
      <p className={layout.subdued}>
        {name} · {unit}
      </p>
      <figure className={chart}>
        <div className={axis} aria-hidden="true">
          <span>{formatCount(axisMax)}</span>
          <span>{formatCount(axisMax / 2)}</span>
          <span>0</span>
        </div>
        <svg viewBox="0 0 300 118" preserveAspectRatio="none" role="img" aria-label={`${name} 추이`}>
          <path d="M0 2H300 M0 59H300 M0 116H300" className={grid} vectorEffect="non-scaling-stroke" />
          <path d={segments.join(' ')} className={line} vectorEffect="non-scaling-stroke" />
          {points.map(
            ({ day, count }, index) =>
              count !== null &&
              (index === 0 || points[index - 1]?.count === null) &&
              (index === points.length - 1 || points[index + 1]?.count === null) && (
                <circle
                  key={day}
                  cx={(index * 298) / Math.max(1, points.length - 1) + 1}
                  cy={116 - (count / axisMax) * 114}
                  r="2.2"
                  className={point}
                />
              ),
          )}
        </svg>
        <div className={cx(layout.row, layout.spaceBetween, dates)} aria-hidden="true">
          {[first, midpoint, last].map(
            (point, index) => point && <span key={index}>{point.day.slice(5).replace('-', '.')}</span>,
          )}
        </div>
      </figure>
      <details>
        <summary className={layout.subdued}>일별 수치 보기</summary>
        <div className={layout.tableScroll}>
          <table>
            <thead>
              <tr>
                <th scope="col">날짜 (KST)</th>
                <th scope="col">{name}</th>
              </tr>
            </thead>
            <tbody>
              {points.map(({ day, count }) => (
                <tr key={day}>
                  <th scope="row">{day}</th>
                  <td>{count === null ? '수집 미확인' : `${formatCount(count)}${unit}`}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </details>
    </>
  );
};

const chart = css`
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  gap: 0.2rem 0.4rem;
  margin: 0;
  & svg {
    width: 100%;
    height: 7.5rem;
  }
`;
const axis = css`
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  text-align: right;
  color: var(--color-ink-soft);
  font-size: 0.72rem;
`;
const dates = css`
  grid-column: 2;
  color: var(--color-ink-soft);
  font-size: 0.72rem;
`;
const grid = css`
  stroke: var(--color-border-strong);
  fill: none;
  stroke-width: 1;
`;
const line = css`
  stroke: var(--color-brand-blue-ink);
  fill: none;
  stroke-width: 2;
  stroke-linejoin: round;
  stroke-linecap: round;
`;
const point = css`
  fill: var(--color-brand-blue-ink);
`;
export default AdminTrendChart;
