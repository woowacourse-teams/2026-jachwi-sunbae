import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useCallback, useSyncExternalStore } from 'react';

import { usePublicConfig } from '@/shared/config/PublicConfigContext';

import { hasNaverAuthFailed, loadNaverPanorama, NAVER_AUTH_FAILURE_EVENT } from '../lib/naverMapEngine';

/**
 * 네이버 로드뷰 서브모듈. `enabled`가 처음 true가 될 때(로드뷰 칸이 화면에 들어올 때) 한 번 받는다.
 * 실제 네이버 지도를 쓰지 않는 설정(데모 지도, Client ID 없음)이면 `isLive`가 false이고 받지 않는다.
 */
const useNaverPanoramaSdk = (enabled: boolean) => {
  const config = usePublicConfig();
  const clientId = config.mapProviderMode === 'naver' ? (config.naverMapClientId ?? '') : '';
  const isLive = clientId !== '';
  const client = useQueryClient();
  const subscribe = useCallback(
    (notify: () => void) => {
      if (!isLive) return () => undefined;
      const onFailure = () => {
        client.removeQueries({ queryKey: ['naver-panorama-sdk'] });
        notify();
      };
      window.addEventListener(NAVER_AUTH_FAILURE_EVENT, onFailure);
      return () => window.removeEventListener(NAVER_AUTH_FAILURE_EVENT, onFailure);
    },
    [client, isLive],
  );
  const failed = useSyncExternalStore(subscribe, hasNaverAuthFailed);
  const sdk = useQuery({
    queryKey: ['naver-panorama-sdk', clientId],
    queryFn: async () => {
      await loadNaverPanorama(clientId);
      return true;
    },
    enabled: isLive && enabled && !failed,
    staleTime: Number.POSITIVE_INFINITY,
    gcTime: 0,
    retry: false,
  });
  return { isLive, isReady: !failed && sdk.isSuccess, isError: failed || sdk.isError };
};

export default useNaverPanoramaSdk;
