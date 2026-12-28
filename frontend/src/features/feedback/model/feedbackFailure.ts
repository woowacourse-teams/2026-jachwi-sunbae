import { ApiError } from '@/features/auth/api/apiClient';

type FeedbackFailure = {
  title: string;
  description: string;
  fields?: readonly string[];
  canRetry?: boolean;
  needsNewId?: boolean;
  authenticationEnded?: boolean;
};

const repair: FeedbackFailure = {
  title: '의견을 보내기 전에 입력을 확인해 주세요',
  description: '표시된 항목을 수정한 뒤 보내 주세요.',
  needsNewId: true,
};

export const getFeedbackFailure = (error: unknown): FeedbackFailure => {
  if (error instanceof ApiError) {
    if (error.kind === 'authentication-ended' || error.status === 401)
      return {
        title: '회원 인증을 이어갈 수 없어요',
        description: '마이페이지로 돌아가 다시 시작해 주세요.',
        authenticationEnded: true,
      };

    switch (error.code) {
      case 'FEEDBACK_INVALID_INPUT':
      case 'FEEDBACK_INVALID_ATTACHMENT':
        return {
          ...repair,
          fields: error.invalidFields.length > 0 ? error.invalidFields : ['feedback'],
        };
      case 'FEEDBACK_DAILY_LIMIT_EXCEEDED':
        return {
          title: '오늘 보낼 수 있는 의견을 모두 보냈어요',
          description: '작성한 내용과 첨부는 남아 있어요. 한국 시간으로 자정 이후에 다시 보내 주세요.',
          canRetry: true,
        };
      case 'FEEDBACK_REQUEST_LIMIT_EXCEEDED':
      case 'FEEDBACK_SUBMISSION_IN_PROGRESS':
        return {
          title: '아직 의견 접수를 확인할 수 없어요',
          description:
            error.retryAfterSeconds === null
              ? '작성한 내용과 첨부는 남아 있어요. 잠시 후 다시 보내 주세요.'
              : `작성한 내용과 첨부는 남아 있어요. ${error.retryAfterSeconds}초 후 다시 보내 주세요.`,
          canRetry: true,
        };
      case 'FEEDBACK_SUBMISSION_MISMATCH':
        return {
          title: '이 제출을 다시 보낼 수 없어요',
          description: '보낼 내용이 맞는지 확인한 뒤 새 의견으로 보내 주세요.',
          needsNewId: true,
        };
      case 'FEEDBACK_NOT_AVAILABLE':
        return {
          title: '의견 접수를 이용할 수 없어요',
          description: '잠시 후 다시 시도해 주세요. 작성한 내용과 첨부는 남아 있어요.',
          canRetry: true,
        };
      default:
        if (error.status === 413) return { ...repair, fields: ['screenshots'] };
    }
  }

  return {
    title: '의견 접수를 확인하지 못했어요',
    description: '작성한 내용과 첨부는 남아 있어요. 연결 상태를 확인한 뒤 다시 보내 주세요.',
    canRetry: true,
  };
};
