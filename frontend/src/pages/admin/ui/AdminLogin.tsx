import { css, cx } from '@emotion/css';
import { useState } from 'react';

import type { AdminCredentials } from '@/features/admin/api/adminApi';
import { AdminApiError, describeAdminError, isAdminUnauthorized } from '@/features/admin/api/adminApi';
import { Button } from '@/shared/ui/button/Button';
import TextField from '@/shared/ui/text-field/TextField';

import * as layout from './AdminLayout.styles';

type AdminLoginProps = {
  login: (credentials: AdminCredentials) => Promise<void>;
  isChanging: boolean;
  error: unknown;
  expired: boolean;
};

const AdminLogin = ({ login, isChanging, error, expired }: AdminLoginProps) => {
  const [adminId, setAdminId] = useState('');
  const [code, setCode] = useState('');
  const message = expired ? '관리자 세션이 종료되었습니다. 다시 접속해 주세요.' : describeLoginError(error);
  return (
    <section className={cx(layout.panel, layout.stack, card)} aria-labelledby="admin-login-title">
      <h1 id="admin-login-title">관리자 접속</h1>
      <p className={layout.subdued}>개인 관리자 ID와 접속 코드를 입력해 주세요.</p>
      {message && (
        <p className={layout.notice} role="alert">
          {message}
        </p>
      )}
      <form
        className={layout.stack}
        onSubmit={(event) => {
          event.preventDefault();
          if (isChanging || !adminId || !code) return;
          const submitted = code;
          setCode('');
          void login({ adminId: adminId.trim().toLowerCase(), code: submitted });
        }}
      >
        <TextField
          label="관리자 ID"
          autoComplete="username"
          minLength={2}
          maxLength={48}
          required
          value={adminId}
          onChange={(event) => setAdminId(event.target.value)}
          disabled={isChanging}
        />
        <TextField
          label="접속 코드"
          type="password"
          autoComplete="current-password"
          minLength={16}
          maxLength={64}
          required
          value={code}
          onChange={(event) => setCode(event.target.value)}
          disabled={isChanging}
        />
        <Button variant="soft" type="submit" fullWidth isLoading={isChanging} loadingLabel="접속 중…">
          접속하기
        </Button>
      </form>
    </section>
  );
};
const describeLoginError = (error: unknown): string | null => {
  if (!error) return null;
  if (isAdminUnauthorized(error)) return '관리자 ID와 접속 코드를 확인해 주세요.';
  if (error instanceof AdminApiError && error.status === 429)
    return '접속 시도 한도에 도달했습니다. 잠시 후 다시 시도해 주세요.';
  if (error instanceof AdminApiError && error.status === 403) return '관리자 접속이 허용된 주소에서 열어 주세요.';
  if (error instanceof AdminApiError && error.status === 400) return '관리자 ID와 접속 코드의 형식을 확인해 주세요.';
  return describeAdminError(error);
};
const card = css`
  width: min(100%, 26rem);
  margin: clamp(1rem, 8vw, 5rem) auto;
`;
export default AdminLogin;
