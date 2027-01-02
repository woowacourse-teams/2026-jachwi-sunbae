import { useEffect, useEffectEvent, useRef } from 'react';

/** 같은 출처의 열린 화면에 민감한 값 없이 새로 확인할 필요를 알린다. */
const useBroadcastSignal = (name: string, onSignal: () => void) => {
  const channel = useRef<BroadcastChannel | null>(null);
  const notify = useEffectEvent(onSignal);

  useEffect(() => {
    if (typeof BroadcastChannel === 'undefined') return;
    let current: BroadcastChannel;
    try {
      current = new BroadcastChannel(name);
    } catch (error) {
      if (error instanceof DOMException) return;
      throw error;
    }
    channel.current = current;
    const receive = (event: MessageEvent<unknown>) => {
      if (event.data === 'changed') notify();
    };
    current.addEventListener('message', receive);
    return () => {
      current.removeEventListener('message', receive);
      channel.current = null;
      current.close();
    };
  }, [name]);

  return () => channel.current?.postMessage('changed');
};

export default useBroadcastSignal;
