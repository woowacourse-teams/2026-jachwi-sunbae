import { css } from '@emotion/css';

export const shell = css`
  min-height: 100dvh;
  display: grid;
  grid-template-columns: 12rem minmax(0, 1fr);
  background: var(--color-page-subtle);
  color: var(--color-ink);

  @media (max-width: 46rem) {
    grid-template-columns: minmax(0, 1fr);
  }
`;

export const sidebar = css`
  display: flex;
  flex-direction: column;
  gap: 1.25rem;
  background: var(--color-surface);
  padding: var(--space-md);
  border-right: 1px solid var(--color-border);
  & nav {
    display: grid;
    gap: 0.25rem;
  }
  & nav button {
    justify-content: flex-start;
    text-align: left;
    white-space: nowrap;
    border-color: transparent;
    background: transparent;
  }
  & nav button:hover {
    background: var(--color-surface-muted);
  }
  & nav button[aria-current='page'] {
    background: color-mix(in srgb, var(--color-brand-yellow) 23%, var(--color-surface));
    color: var(--color-ink);
  }
  @media (max-width: 46rem) {
    gap: 0.5rem;
    padding: var(--space-sm);
    border-right: 0;
    border-bottom: 1px solid var(--color-border);
    & nav {
      grid-template-columns: repeat(4, minmax(0, 1fr));
    }
    & nav button {
      justify-content: center;
      padding-inline: 0.2rem;
      font-size: clamp(0.66rem, 2.3vw, 0.8rem);
    }
  }
`;

export const brand = css`
  display: flex;
  align-items: center;
  gap: 0.55rem;
  color: var(--color-ink);
  font-weight: 800;

  & span {
    display: grid;
    gap: 0.12rem;
  }
  & small {
    font-size: 0.68rem;
    font-weight: 550;
    color: var(--color-ink-soft);
  }
`;

export const brandHome = css`
  display: block;
  flex: none;
  border-radius: var(--radius-md);

  & img {
    display: block;
    border-radius: inherit;
  }

  &:focus-visible {
    outline: 2px solid var(--color-focus);
    outline-offset: 3px;
  }
`;

export const content = css`
  display: grid;
  align-content: start;
  gap: var(--space-md);
  min-width: 0;
  max-width: 100rem;
  margin: 0 auto;
  padding: clamp(0.85rem, 2.4vw, 1.65rem);

  & :is(h1, h2, h3, p, dl, dd, ul) {
    margin: 0;
  }
  & ul {
    padding: 0;
  }
  & :is(h1, h2, h3, p, dt, time, small) {
    word-break: keep-all;
    overflow-wrap: anywhere;
  }
  & h1 {
    font-size: clamp(1.5rem, 2.3vw, 1.9rem);
    line-height: 1.25;
    letter-spacing: -0.035em;
  }
  & h2 {
    font-size: 1.1rem;
    line-height: 1.4;
  }
  & h3 {
    font-size: 0.95rem;
    line-height: 1.4;
  }
  & p {
    line-height: 1.55;
  }
`;

export const panel = css`
  min-width: 0;
  padding: var(--space-md);
  border: 1px solid var(--color-border);
  border-radius: var(--radius-card);
  background: var(--color-surface);
`;

export const stack = css`
  min-width: 0;
  display: grid;
  gap: var(--space-sm);
  align-content: start;
`;

export const row = css`
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.45rem var(--space-sm);
  min-width: 0;
`;

export const spaceBetween = css`
  justify-content: space-between;
`;

export const subdued = css`
  color: var(--color-ink-soft);
  font-size: 0.8rem;
  word-break: keep-all;
  overflow-wrap: anywhere;
`;

export const notice = css`
  border-radius: var(--radius-sm);
  padding: var(--space-sm);
  background: var(--color-surface-muted);
  color: var(--color-ink);
  font-size: 0.88rem;
`;

export const tableScroll = css`
  min-width: 0;
  max-width: 100%;
  overflow-x: auto;
  & table {
    width: 100%;
    border-collapse: collapse;
    text-align: left;
    font-size: 0.86rem;
  }
  & th,
  & td {
    padding: 0.62rem 0.72rem;
    border-bottom: 1px solid var(--color-border);
    vertical-align: middle;
  }
  & thead th {
    background: var(--color-surface-muted);
    white-space: nowrap;
  }
  & tbody tr:last-child > * {
    border-bottom: 0;
  }
  & td:last-child {
    font-variant-numeric: tabular-nums;
  }
`;

export const field = css`
  display: grid;
  gap: 0.25rem;
  min-width: 0;
  font-size: 0.8rem;
  font-weight: 650;
  & select {
    width: 100%;
    min-height: 2.65rem;
    padding: 0.45rem;
    border: 1px solid var(--color-border-strong);
    border-radius: var(--radius-sm);
    background: var(--color-surface);
    color: var(--color-ink);
  }
`;

export const selected = css`
  &[aria-pressed='true'] {
    background: color-mix(in srgb, var(--color-brand-yellow) 23%, var(--color-surface));
    color: var(--color-ink);
  }
`;
