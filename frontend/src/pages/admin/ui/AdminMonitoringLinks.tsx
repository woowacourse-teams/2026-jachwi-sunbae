import { css, cx } from '@emotion/css';

import * as layout from './AdminLayout.styles';

const links = [
  {
    label: 'CloudWatch',
    href: 'https://ap-northeast-2.console.aws.amazon.com/cloudwatch/home?region=ap-northeast-2#dashboards/dashboard/jachwi-sunbae-operations',
  },
  { label: 'PostHog', href: 'https://us.posthog.com/project/579863' },
  {
    label: 'Grafana',
    href: 'https://grafana.jachwi-sunbae.kr/d/jachwi-prod-mon/d7fa939?from=now-15m&to=now&timezone=browser&refresh=1m',
  },
];

const AdminMonitoringLinks = ({ sidebar = false }: { sidebar?: boolean }) => (
  <div className={sidebar ? railLinks : layout.row} role="group" aria-label="외부 운영 도구">
    {sidebar && <strong className={layout.subdued}>운영 도구</strong>}
    {links.map(({ label, href }) => (
      <a key={label} className={cx(layout.subdued, link)} href={href} target="_blank" rel="noopener noreferrer">
        {label} <span aria-hidden="true">↗</span>
      </a>
    ))}
  </div>
);

const link = css`
  text-decoration: underline;
  text-underline-offset: 0.15em;
  white-space: nowrap;
`;
const railLinks = css`
  display: grid;
  justify-items: start;
  gap: 0.55rem;
  border-top: 1px solid var(--color-border);
  padding-top: var(--space-sm);
  @media (max-width: 46rem) {
    display: none;
  }
`;

export default AdminMonitoringLinks;
