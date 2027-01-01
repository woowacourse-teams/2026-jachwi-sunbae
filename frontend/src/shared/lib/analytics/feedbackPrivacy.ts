import { MY_FEEDBACK_PATH } from '@/shared/lib/navigation/appPaths';

export const FEEDBACK_API_PATH = '/api/feedbacks';

export const isFeedbackScreen = (): boolean =>
  typeof window !== 'undefined' && window.location.pathname.replace(/\/+$/, '') === MY_FEEDBACK_PATH;
