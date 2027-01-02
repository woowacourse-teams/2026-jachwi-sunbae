import { css, cx } from '@emotion/css';
import { useState } from 'react';
import { Link } from 'react-router-dom';

import type { AdminSession } from '@/features/admin/api/adminApi';
import { useAdminAccess } from '@/features/admin/api/useAdminAccess';
import { LOGO_DUCK } from '@/shared/assets/imageAssets';
import useDocumentTitle from '@/shared/lib/hooks/useDocumentTitle';
import { HOME_PATH } from '@/shared/lib/navigation/appPaths';
import { Button } from '@/shared/ui/button/Button';
import PageLoading from '@/shared/ui/page-loading/PageLoading';

import AdminDashboard from './ui/AdminDashboard';
import AdminErrorExplorer from './ui/AdminErrorExplorer';
import AdminFeedback from './ui/AdminFeedback';
import AdminLogin from './ui/AdminLogin';
import AdminMonitoringLinks from './ui/AdminMonitoringLinks';
import AdminServiceData from './ui/AdminServiceData';

import * as layout from './ui/AdminLayout.styles';

const menus = [
  { id: 'dashboard', label: '대시보드' },
  { id: 'feedback', label: '의견 관리' },
  { id: 'data', label: '서비스 데이터' },
  { id: 'logs', label: '오류 조회' },
] as const;
type Menu = (typeof menus)[number]['id'];

const Brand = () => (
  <div className={layout.brand}>
    <Link className={layout.brandHome} to={HOME_PATH} aria-label="자취선배 홈">
      <img src={LOGO_DUCK.src} srcSet={`${LOGO_DUCK.src} 1x, ${LOGO_DUCK.src2x} 2x`} width={40} height={40} alt="" />
    </Link>
    <span>
      자취선배<small>운영 관리자</small>
    </span>
  </div>
);

const AdminPage = () => {
  useDocumentTitle('운영 관리자');
  const auth = useAdminAccess();

  if (!auth.access) {
    return (
      <main className={cx(entry, 'ph-no-capture ph-sensitive')}>
        <header className={top}>
          <Brand />
        </header>
        <div className={layout.content}>
          {auth.isChecking ? (
            <PageLoading label="관리자 세션 확인 중" />
          ) : auth.logoutFailed ? (
            <section className={cx(layout.panel, layout.stack)} aria-label="관리자 로그아웃">
              <p role="alert">서버에서 로그아웃을 확인하지 못했습니다.</p>
              <Button variant="secondary" isLoading={auth.isChanging} onClick={() => void auth.logout()}>
                로그아웃 다시 시도
              </Button>
            </section>
          ) : (
            <AdminLogin login={auth.login} error={auth.error} expired={auth.expired} isChanging={auth.isChanging} />
          )}
        </div>
      </main>
    );
  }

  return (
    <AdminWorkspace
      key={auth.access.adminId}
      session={auth.access}
      onUnauthorized={auth.expire}
      onLogout={() => void auth.logout()}
    />
  );
};

type WorkspaceProps = { session: AdminSession; onUnauthorized: () => void; onLogout: () => void };
const AdminWorkspace = ({ session, onUnauthorized, onLogout }: WorkspaceProps) => {
  const [menu, setMenu] = useState<Menu>('dashboard');
  const [feedback, setFeedback] = useState<{ id: string | null; pending: boolean }>({ id: null, pending: false });

  return (
    <div className={cx(layout.shell, 'ph-no-capture ph-sensitive')}>
      <aside className={layout.sidebar}>
        <Brand />
        <nav aria-label="관리자 메뉴">
          {menus.map(({ id, label }) => (
            <Button
              key={id}
              variant="neutral"
              aria-current={menu === id ? 'page' : undefined}
              onClick={() => {
                if (id === 'feedback' && menu !== id) setFeedback({ id: null, pending: false });
                setMenu(id);
              }}
            >
              {label}
            </Button>
          ))}
        </nav>
        <AdminMonitoringLinks sidebar />
      </aside>
      <div className={workspace}>
        <header className={cx(top, layout.row)}>
          <span className={layout.subdued}>관리자 · {session.adminId}</span>
          <Button variant="neutral" onClick={onLogout}>
            관리자 로그아웃
          </Button>
        </header>
        <main className={layout.content}>
          {menu === 'dashboard' && (
            <AdminDashboard
              onUnauthorized={onUnauthorized}
              onOpenFeedback={(id) => {
                setFeedback({ id, pending: id === null });
                setMenu('feedback');
              }}
            />
          )}
          {menu === 'feedback' && (
            <AdminFeedback
              adminId={session.adminId}
              initialId={feedback.id}
              pending={feedback.pending}
              onUnauthorized={onUnauthorized}
            />
          )}
          {menu === 'data' && <AdminServiceData onUnauthorized={onUnauthorized} />}
          {menu === 'logs' && (
            <>
              <header className={cx(layout.row, layout.spaceBetween)}>
                <h1>오류 조회</h1>
                <AdminMonitoringLinks />
              </header>
              <AdminErrorExplorer onUnauthorized={onUnauthorized} />
            </>
          )}
        </main>
      </div>
    </div>
  );
};

const workspace = css`
  min-width: 0;
`;
const entry = css`
  min-height: 100dvh;
  background: var(--color-page-subtle);
  color: var(--color-ink);
`;
const top = css`
  min-height: 3.25rem;
  justify-content: flex-end;
  padding: 0.55rem clamp(0.85rem, 2.4vw, 1.65rem);
  border-bottom: 1px solid var(--color-border);
  background: var(--color-surface);
`;

export default AdminPage;
