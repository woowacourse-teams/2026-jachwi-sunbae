import { useQuery } from '@tanstack/react-query';

import { usePublicConfig } from '@/shared/config/PublicConfigContext';
import type { PublicConfig } from '@/shared/config/publicConfigTypes';

import { isAdminUnauthorized } from './adminApi';

export function useAdminQuery<T>(
  key: readonly unknown[],
  load: (config: PublicConfig, signal: AbortSignal) => Promise<T>,
  onUnauthorized: () => void,
) {
  const config = usePublicConfig();
  return useQuery({
    queryKey: ['admin', ...key],
    queryFn: async ({ signal }) => {
      try {
        return await load(config, signal);
      } catch (error) {
        if (!signal.aborted && isAdminUnauthorized(error)) onUnauthorized();
        throw error;
      }
    },
    retry: false,
    gcTime: 0,
    refetchOnWindowFocus: false,
  });
}
