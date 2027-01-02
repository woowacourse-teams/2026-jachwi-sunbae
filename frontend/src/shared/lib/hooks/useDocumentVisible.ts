import { useEffect, useEffectEvent } from 'react';

const useDocumentVisible = (onVisible: () => void, enabled: boolean) => {
  const notify = useEffectEvent(onVisible);
  useEffect(() => {
    if (!enabled) return;
    const handle = () => {
      if (document.visibilityState === 'visible') notify();
    };
    document.addEventListener('visibilitychange', handle);
    return () => document.removeEventListener('visibilitychange', handle);
  }, [enabled]);
};

export default useDocumentVisible;
