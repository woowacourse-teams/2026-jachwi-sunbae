import { ApiError } from '@/features/auth/api/apiClient';

import type { FeedbackSubmission } from './feedback';

const failureActions = {
  edit: { canEdit: true, reuseRequest: false, submitLabel: '의견 보내기' },
  limited: { canEdit: true, reuseRequest: true, submitLabel: '다시 보내기' },
  retry: { canEdit: false, reuseRequest: true, submitLabel: '다시 보내기' },
  new: { canEdit: true, reuseRequest: false, submitLabel: '새 의견 보내기' },
  'authentication-ended': { canEdit: false, reuseRequest: false, submitLabel: '마이페이지로 돌아가기' },
};

type FailureNotice = {
  kind: keyof typeof failureActions;
  title: string;
  description: string;
  fields?: readonly string[];
};

const repair = (fields: readonly string[]): FailureNotice => ({
  kind: 'edit',
  title: '의견을 보내기 전에 입력을 확인해 주세요',
  description: '표시된 항목을 수정한 뒤 보내 주세요.',
  fields,
});

const describeFailure = (error: unknown, previous: FailureNotice | null): FailureNotice => {
  // 재시도가 요청 제한에 걸려도 이전 전송의 접수 여부는 여전히 알 수 없다.
  const limitKind = previous?.kind === 'retry' ? 'retry' : 'limited';
  if (error instanceof ApiError) {
    if (error.kind === 'authentication-ended' || error.status === 401)
      return {
        title: '회원 인증을 이어갈 수 없어요',
        description: '마이페이지로 돌아가 다시 시작해 주세요.',
        kind: 'authentication-ended',
      };

    switch (error.code) {
      case 'FEEDBACK_INVALID_INPUT':
      case 'FEEDBACK_INVALID_ATTACHMENT':
        return repair(error.invalidFields.length > 0 ? error.invalidFields : ['feedback']);
      case 'FEEDBACK_DAILY_LIMIT_EXCEEDED':
        return {
          title: '오늘 보낼 수 있는 의견을 모두 보냈어요',
          description: '작성한 내용과 첨부는 남아 있어요. 한국 시간으로 자정 이후에 다시 보내 주세요.',
          kind: limitKind,
        };
      case 'FEEDBACK_REQUEST_LIMIT_EXCEEDED':
        return {
          title: '잠시 후 다시 보내 주세요',
          description:
            error.retryAfterSeconds === null
              ? '요청이 많아 지금은 보낼 수 없어요.'
              : `${error.retryAfterSeconds}초 후에 다시 보낼 수 있어요.`,
          kind: limitKind,
        };
      case 'FEEDBACK_SUBMISSION_IN_PROGRESS':
        return {
          title: '아직 의견 접수를 확인할 수 없어요',
          description: '같은 의견을 보내고 있어요. 잠시 후 다시 보내 주세요.',
          kind: 'retry',
        };
      case 'FEEDBACK_SUBMISSION_MISMATCH':
      case 'FEEDBACK_NOT_AVAILABLE':
        return {
          title: '이 제출을 다시 보낼 수 없어요',
          description: '작성한 내용을 확인한 뒤 새 의견으로 보내 주세요.',
          kind: 'new',
        };
      default:
        if (error.status === 413) return repair(['screenshots']);
    }
  }

  return {
    title: '의견 접수를 확인하지 못했어요',
    description: '작성한 내용과 첨부는 남아 있어요. 연결 상태를 확인한 뒤 같은 의견을 다시 보내 주세요.',
    kind: 'retry',
  };
};

export const getFeedbackFailure = (error: unknown, previous: FailureNotice | null, request: FeedbackSubmission) => {
  const notice = describeFailure(error, previous);
  const action = failureActions[notice.kind];
  return {
    ...notice,
    canEdit: action.canEdit,
    submitLabel: action.submitLabel,
    retry: action.reuseRequest ? request : null,
    authenticationEnded: notice.kind === 'authentication-ended',
  };
};
