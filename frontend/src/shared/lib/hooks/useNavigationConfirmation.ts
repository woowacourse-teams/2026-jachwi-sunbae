import { useEffect, useRef, useState } from 'react';

import { registerNavigationGuard } from '@/shared/lib/navigation/guardedHistory';

export const useNavigationConfirmation = (hasChanges: boolean, isBusy: () => boolean) => {
  const resolve = useRef<((proceed: boolean) => void) | null>(null);
  const returnFocusRef = useRef<HTMLElement | null>(null);
  const [isOpen, setIsOpen] = useState(false);

  useEffect(() => {
    const unregister = registerNavigationGuard({
      shouldFlush: () => hasChanges || isBusy(),
      confirmNavigation: () => {
        if (isBusy()) return Promise.resolve(false);
        returnFocusRef.current = document.activeElement instanceof HTMLElement ? document.activeElement : null;
        setIsOpen(true);
        return new Promise((finish) => {
          resolve.current = finish;
        });
      },
    });

    return unregister;
  }, [hasChanges, isBusy]);

  useEffect(() => {
    if (!hasChanges) return;
    const warn = (event: BeforeUnloadEvent) => event.preventDefault();
    window.addEventListener('beforeunload', warn);
    return () => window.removeEventListener('beforeunload', warn);
  }, [hasChanges]);

  useEffect(() => () => resolve.current?.(false), []);

  return {
    isOpen,
    returnFocusRef,
    answer: (proceed: boolean) => {
      const finish = resolve.current;
      resolve.current = null;
      setIsOpen(false);
      finish?.(proceed);
    },
  };
};
