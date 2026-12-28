import { createContext, type ReactNode, use } from 'react';

import { useAuthentication } from '@/features/auth/model/useAuthentication';

import { useFeedbackSubmission } from './useFeedbackSubmission';

const FeedbackSessionContext = createContext<ReturnType<typeof useFeedbackSubmission> | null>(null);

export const FeedbackSessionProvider = ({ enabled, children }: { enabled: boolean; children: ReactNode }) => {
  const { session } = useAuthentication();
  const key = enabled ? String(session?.memberId ?? '') : null;
  const model = useFeedbackSubmission(key);
  return <FeedbackSessionContext value={model}>{children}</FeedbackSessionContext>;
};

export const useFeedbackSession = () => {
  const model = use(FeedbackSessionContext);
  if (model === null) throw new Error('의견 작성 세션을 찾지 못했습니다.');
  return model;
};
