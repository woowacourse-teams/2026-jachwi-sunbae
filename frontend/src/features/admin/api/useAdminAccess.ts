import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useCallback, useState } from 'react';

import { usePublicConfig } from '@/shared/config/PublicConfigContext';
import useAbortableRequest from '@/shared/lib/hooks/useAbortableRequest';
import useBroadcastSignal from '@/shared/lib/hooks/useBroadcastSignal';
import useDocumentVisible from '@/shared/lib/hooks/useDocumentVisible';
import useTimeout from '@/shared/lib/hooks/useTimeout';

import type { AdminCredentials, AdminSession } from './adminApi';
import { createAdminSession, deleteAdminSession, fetchAdminSession, isAdminUnauthorized } from './adminApi';

export const useAdminAccess = () => {
  const config = usePublicConfig();
  const queryClient = useQueryClient();
  const session = useQuery({
    queryKey: ['admin-session'],
    queryFn: async ({ signal }) => {
      try {
        return await fetchAdminSession(config, signal);
      } catch (error) {
        if (isAdminUnauthorized(error)) return null;
        throw error;
      }
    },
    gcTime: 0,
    retry: false,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
  });
  const [override, setAccess] = useState<AdminSession | null | undefined>(undefined);
  const [isChanging, setIsChanging] = useState(false);
  const [logoutFailed, setLogoutFailed] = useState(false);
  const [expired, setExpired] = useState(false);
  const [actionError, setError] = useState<unknown>(null);
  const action = useAbortableRequest();
  const checking = useAbortableRequest();
  const access = override === undefined ? (session.data ?? null) : override;

  const clear = useCallback(() => {
    checking.current?.abort();
    setAccess(null);
    queryClient.setQueryData(['admin-session'], null);
    void queryClient.cancelQueries({ queryKey: ['admin'] });
    queryClient.removeQueries({ queryKey: ['admin'] });
  }, [checking, queryClient]);

  const expire = useCallback(() => {
    clear();
    setExpired(true);
  }, [clear]);

  const broadcastChange = useBroadcastSignal('jachwi-admin-session', () => {
    if (action.current) return;
    void queryClient.cancelQueries({ queryKey: ['admin-session'] });
    if (access) expire();
    else clear();
  });

  const recheck = async () => {
    if (!access || action.current || checking.current) return;
    const controller = new AbortController();
    checking.current = controller;
    try {
      const refreshed = await fetchAdminSession(config, controller.signal);
      if (!controller.signal.aborted && !action.current) {
        if (refreshed.adminId !== access.adminId) clear();
        setAccess(refreshed);
      }
    } catch (failure) {
      if (controller.signal.aborted || action.current) return;
      if (isAdminUnauthorized(failure)) expire();
      else {
        clear();
        setError(failure);
      }
    } finally {
      checking.current = null;
    }
  };

  const end = access ? Math.min(Date.parse(access.expiresAt), Date.parse(access.idleExpiresAt)) : null;
  useTimeout(() => void recheck(), end === null ? null : Math.max(5000, end - Date.now()), access);
  useDocumentVisible(() => void recheck(), access !== null);

  const login = async (credentials: AdminCredentials) => {
    if (action.current) return;
    const controller = new AbortController();
    action.current = controller;
    setAccess(null);
    setIsChanging(true);
    setError(null);
    setExpired(false);
    try {
      const session = await createAdminSession(config, credentials, controller.signal);
      if (!controller.signal.aborted) {
        setAccess(session);
        broadcastChange();
      }
    } catch (failure) {
      if (!controller.signal.aborted) setError(failure);
    } finally {
      action.current = null;
      if (!controller.signal.aborted) setIsChanging(false);
    }
  };

  const logout = async () => {
    if (action.current) return;
    const controller = new AbortController();
    action.current = controller;
    clear();
    setIsChanging(true);
    setExpired(false);
    setError(null);
    try {
      await deleteAdminSession(config, controller.signal);
      if (!controller.signal.aborted) {
        setLogoutFailed(false);
        broadcastChange();
      }
    } catch (failure) {
      if (!controller.signal.aborted && failure instanceof Error) setLogoutFailed(true);
    } finally {
      action.current = null;
      if (!controller.signal.aborted) setIsChanging(false);
    }
  };

  return {
    access,
    isChecking: override === undefined && session.isPending,
    isChanging,
    error: actionError ?? (override === undefined ? session.error : null),
    expired,
    logoutFailed,
    login,
    logout,
    expire,
  };
};
