import { useEffect, useRef } from 'react';

/** 현재 화면이 소유한 요청을 화면을 떠날 때 취소한다. */
const useAbortableRequest = () => {
  const active = useRef<AbortController | null>(null);
  useEffect(() => () => active.current?.abort(), []);
  return active;
};

export default useAbortableRequest;
