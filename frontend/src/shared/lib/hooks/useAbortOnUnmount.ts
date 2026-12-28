import { type RefObject, useEffect } from 'react';

export const useAbortOnUnmount = (activeRequest: RefObject<AbortController | null>) => {
  useEffect(() => () => activeRequest.current?.abort(), [activeRequest]);
};
