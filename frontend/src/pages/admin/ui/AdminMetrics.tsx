import { css, cx } from '@emotion/css';
import type { ReactNode } from 'react';

import * as layout from './AdminLayout.styles';

export const metricGrid = css`
  display: grid;
  gap: 0.65rem;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 10rem), 1fr));

  @media (max-width: 36rem) {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
`;

export const formatCount = (value: number) => new Intl.NumberFormat('ko-KR').format(value);
export const Metric = ({
  label,
  value,
  context,
  accent = false,
}: {
  label: string;
  value: ReactNode;
  context: string;
  accent?: boolean;
}) => (
  <div className={cx(layout.panel, metric, accent && highlighted)}>
    <dl>
      <dt>{label}</dt>
      <dd>{value}</dd>
    </dl>
    <p className={layout.subdued}>{context}</p>
  </div>
);

const metric = css`
  & dt {
    color: var(--color-ink-soft);
    font-size: 0.83rem;
    font-weight: 700;
  }
  & dd {
    font-size: clamp(1.45rem, 2.75vw, 2.05rem);
    margin-block: 0.25rem;
    line-height: 1.15;
    letter-spacing: -0.04em;
    font-weight: 800;
    font-variant-numeric: tabular-nums;
    overflow-wrap: anywhere;
  }
`;
const highlighted = css`
  background: color-mix(in srgb, var(--color-brand-yellow) 19%, var(--color-surface));
`;
