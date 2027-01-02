import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';

import AppRoutes from '@/app/router/AppRoutes';
import AdminPage from '@/pages/admin/AdminPage';
import { getAccessToken } from '@/features/auth/model/authStore';
import { PublicConfigProvider } from '@/shared/config/PublicConfigContext';

import { server } from '../../server';

const base = 'http://localhost:8080/api';
const instant = '2026-11-10T16:10:00Z';
const summary = { activeAccounts: 1234, newAccountsToday: 12, activeProperties: 567 };
const members = [{ memberId: 321, createdAt: instant, activeProperties: 3, activePhotos: 7 }];
const result = (data: unknown) => HttpResponse.json({ code: 'SUCCESS', message: '성공', data });
const denied = () => HttpResponse.json({ code: 'ADMIN_ACCESS_DENIED', errors: [] }, { status: 401 });
const activeSession = () => ({
  adminId: 'operator',
  expiresAt: new Date(Date.now() + 3_600_000).toISOString(),
  idleExpiresAt: new Date(Date.now() + 1_800_000).toISOString(),
});
const dashboard = {
  fetchedAt: instant,
  from: '2026-10-12',
  to: '2026-11-10',
  summary,
  daily: [{ day: '2026-11-10', newAccounts: 1, newRecords: 2 }],
  receivedFeedback: 0,
  pendingFeedback: 0,
  recentPending: [],
};
const traffic = {
  fetchedAt: instant,
  collected: true,
  visitors: 12,
  converted: 1,
  mapVisitors: 2,
  searches: 1,
  areaSelections: 1,
  routeViews: 1,
  daily: [{ day: '2026-11-10', visitors: 12 }],
};
const renderPage = (route = false) =>
  render(
    <QueryClientProvider client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}>
      <PublicConfigProvider config={{ apiBaseUrl: base }}>
        <MemoryRouter initialEntries={['/admin']}>{route ? <AppRoutes /> : <AdminPage />}</MemoryRouter>
      </PublicConfigProvider>
    </QueryClientProvider>,
  );
const handlers = () =>
  server.use(
    http.get(`${base}/admin/sessions/current`, denied),
    http.post(`${base}/admin/sessions`, () => result(activeSession())),
    http.get(`${base}/admin/dashboard`, () => result(dashboard)),
    http.get(`${base}/admin/dashboard/traffic`, () => result(traffic)),
    http.get(`${base}/admin/summary`, () => result(summary)),
    http.get(`${base}/admin/members`, () => result(members)),
  );
const login = async (user: ReturnType<typeof userEvent.setup>, code = 'test-only-admin-code') => {
  const field = await screen.findByLabelText('관리자 ID');
  if (field instanceof HTMLInputElement && field.value === '') await user.type(field, 'operator');
  await user.type(screen.getByLabelText('접속 코드'), code);
  await user.click(screen.getByRole('button', { name: '접속하기' }));
};

describe('운영 관리자', () => {
  it('관리자 첫 진입은 일반 회원을 만들지 않는다', async () => {
    const memberLogin = vi.fn(denied);
    handlers();
    server.use(http.post(`${base}/auth/login`, memberLogin));
    renderPage(true);
    expect(await screen.findByRole('heading', { name: '관리자 접속' })).toBeInTheDocument();
    expect(memberLogin).not.toHaveBeenCalled();
    expect(getAccessToken()).toBeNull();
  });

  it('로그인에만 개인 코드를 보내고 이후에는 관리자 쿠키로 서비스 데이터를 읽는다', async () => {
    const user = userEvent.setup();
    handlers();
    const post = vi.fn(async ({ request }: { request: Request }) => {
      expect(await request.json()).toEqual({ adminId: 'operator', code: 'test-only-admin-code' });
      return result(activeSession());
    });
    const membersHandler = vi.fn(({ request }: { request: Request }) => {
      expect(request.headers.get('Authorization')).toBeNull();
      expect(request.credentials).toBe('include');
      return result(members);
    });
    server.use(http.post(`${base}/admin/sessions`, post), http.get(`${base}/admin/members`, membersHandler));
    renderPage();
    await login(user);
    expect(await screen.findByText('1,234개')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '서비스 데이터' }));
    expect(await screen.findByRole('rowheader', { name: '321' })).toBeInTheDocument();
    expect(screen.getByText(/2026\. 11\. 11\. (오전|AM) 1:10:00/)).toBeInTheDocument();
    expect(post).toHaveBeenCalledOnce();
    expect(membersHandler).toHaveBeenCalledOnce();
  });

  it('잘못된 코드는 비우고 같은 ID로 다시 인증할 수 있다', async () => {
    const user = userEvent.setup();
    handlers();
    let rejected = false;
    server.use(
      http.post(`${base}/admin/sessions`, () => {
        if (rejected) return result(activeSession());
        rejected = true;
        return denied();
      }),
    );
    renderPage();
    await login(user, 'incorrect-admin-code');
    expect(await screen.findByRole('alert')).toHaveTextContent('관리자 ID와 접속 코드를 확인해 주세요.');
    expect(screen.getByLabelText('접속 코드')).toHaveValue('');
    await login(user);
    expect(await screen.findByText('1,234개')).toBeInTheDocument();
  });

  it('회원 조회 실패와 정상 빈 결과를 구분한다', async () => {
    const user = userEvent.setup();
    handlers();
    server.use(http.get(`${base}/admin/members`, () => new HttpResponse(null, { status: 500 })));
    renderPage();
    await login(user);
    await user.click(await screen.findByRole('button', { name: '서비스 데이터' }));
    expect(await screen.findByText('회원 목록을 불러오지 못했습니다.')).toBeInTheDocument();
    server.use(http.get(`${base}/admin/members`, () => result([])));
    await user.click(screen.getByRole('button', { name: '다시 시도' }));
    expect(await screen.findByText('조회된 회원이 없습니다.')).toBeInTheDocument();
  });

  it('관리자 조회가 401이면 운영 데이터를 지우고 접속 화면으로 돌아간다', async () => {
    const user = userEvent.setup();
    handlers();
    server.use(http.get(`${base}/admin/dashboard`, denied));
    renderPage();
    await login(user);
    expect(await screen.findByText('관리자 세션이 종료되었습니다. 다시 접속해 주세요.')).toBeInTheDocument();
    expect(screen.queryByText('1,234개')).not.toBeInTheDocument();
  });

  it('로그아웃이 서버 세션을 회수하고 다시 진입해도 접속 화면을 표시한다', async () => {
    const user = userEvent.setup();
    handlers();
    const deleted = vi.fn(() => new HttpResponse(null, { status: 204 }));
    server.use(http.delete(`${base}/admin/sessions/current`, deleted));
    const view = renderPage();
    await login(user);
    await user.click(await screen.findByRole('button', { name: '관리자 로그아웃' }));
    await waitFor(() => expect(deleted).toHaveBeenCalledOnce());
    expect(await screen.findByRole('heading', { name: '관리자 접속' })).toBeInTheDocument();
    view.unmount();
    renderPage();
    expect(await screen.findByRole('heading', { name: '관리자 접속' })).toBeInTheDocument();
  });

  it('오류 조회에서 세 운영 도구 링크를 제공한다', async () => {
    const user = userEvent.setup();
    handlers();
    renderPage();
    await login(user);
    await user.click(await screen.findByRole('button', { name: /^오류 조회$/ }));
    const links = within(within(screen.getByRole('main')).getByRole('group', { name: '외부 운영 도구' }));
    expect(links.getByRole('link', { name: 'CloudWatch' })).toBeInTheDocument();
    expect(links.getByRole('link', { name: 'PostHog' })).toBeInTheDocument();
    expect(links.getByRole('link', { name: 'Grafana' })).toHaveAttribute(
      'href',
      'https://grafana.jachwi-sunbae.kr/d/jachwi-prod-mon/d7fa939?from=now-15m&to=now&timezone=browser&refresh=1m',
    );
  });
});
