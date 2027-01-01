import { useLayoutEffect, useRef } from 'react';

export const useSessionRequest = (sessionKey: string | null) => {
  const activeRequest = useRef<AbortController | null>(null);

  useLayoutEffect(() => {
    return () => {
      activeRequest.current?.abort();
      activeRequest.current = null;
    };
  }, [sessionKey]);

  return activeRequest;
};
