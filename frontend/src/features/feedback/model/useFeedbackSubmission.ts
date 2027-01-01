import { useCallback, useState } from 'react';

import { usePublicConfig } from '@/shared/config/PublicConfigContext';
import { useAbortOnUnmount } from '@/shared/lib/hooks/useAbortOnUnmount';

import { submitFeedback } from '../api/submitFeedback';
import {
  type FeedbackDraft,
  type FeedbackSubmission,
  type FeedbackType,
  MAX_CONTENT_LENGTH,
  normalizeFeedbackContent,
  type Screenshot,
} from './feedback';
import { getFeedbackFailure } from './feedbackFailure';

type DraftValidation = { field: 'type' | 'content' } | { payload: FeedbackSubmission };
type Failure = ReturnType<typeof getFeedbackFailure>;
type SubmissionState =
  | { status: 'idle' }
  | { status: 'sending' }
  | { status: 'failed'; failure: Failure; retry: FeedbackSubmission | null }
  | { status: 'received' };

type Draft = { type: FeedbackType | null; content: string; screenshots: Screenshot[] };

type Session = {
  key: string | null;
  activeRequest: { current: AbortController | null };
  draft: Draft;
  nextScreenshotKey: number;
  validate: boolean;
  submission: SubmissionState;
};

const emptyDraft = (): Draft => ({ type: null, content: '', screenshots: [] });

const createSession = (key: string | null): Session => ({
  key,
  activeRequest: { current: null },
  draft: emptyDraft(),
  nextScreenshotKey: 0,
  validate: false,
  submission: { status: 'idle' },
});

export const useFeedbackSubmission = (key: string | null) => {
  const config = usePublicConfig();
  const [saved, setSession] = useState(() => createSession(key));
  // 회원이나 작성 경로가 바뀌면 새 세션을 만든다. 화면 폭은 작성 세션과 무관하다.
  const session = saved.key === key ? saved : createSession(key);
  if (session !== saved) setSession(session);

  const { activeRequest, draft, submission } = session;
  const isSending = useCallback(() => activeRequest.current !== null, [activeRequest]);
  useAbortOnUnmount(activeRequest);

  const failure = submission.status === 'failed' ? submission.failure : null;
  const retry = submission.status === 'failed' ? submission.retry : null;
  const fields = failure?.kind === 'edit' ? failure.fields : [];
  const received = submission.status === 'received';
  const authenticationEnded = failure?.kind === 'authentication-ended';
  const canEdit =
    submission.status === 'idle' || failure?.kind === 'edit' || failure?.kind === 'new' || failure?.kind === 'limited';

  const update = (change: (previous: Session) => Session) =>
    setSession((previous) => (previous.activeRequest === activeRequest ? change(previous) : previous));

  const edit = (apply: (previous: Session) => Partial<Pick<Session, 'draft' | 'nextScreenshotKey'>>) => {
    if (isSending() || !canEdit) return;
    update((previous) => ({
      ...previous,
      ...apply(previous),
      submission: { status: 'idle' },
    }));
  };

  const changeType = (type: FeedbackType) => edit((previous) => ({ draft: { ...previous.draft, type } }));
  const changeContent = (content: string) => edit((previous) => ({ draft: { ...previous.draft, content } }));
  const addScreenshots = (files: readonly File[]) =>
    edit((previous) => ({
      nextScreenshotKey: previous.nextScreenshotKey + files.length,
      draft: {
        ...previous.draft,
        screenshots: [
          ...previous.draft.screenshots,
          ...files.map((file, index) => ({ key: previous.nextScreenshotKey + index, file })),
        ],
      },
    }));
  const removeScreenshot = (key: number) =>
    edit((previous) => ({
      draft: { ...previous.draft, screenshots: previous.draft.screenshots.filter((item) => item.key !== key) },
    }));

  const normalized = normalizeFeedbackContent(draft.content);
  const count = Array.from(normalized).length;
  const candidate: FeedbackDraft | null =
    draft.type === null
      ? null
      : { type: draft.type, content: normalized, screenshots: draft.screenshots.map(({ file }) => file) };
  const hasDraft = !received && (draft.type !== null || draft.content !== '' || draft.screenshots.length > 0);

  const validateDraft = (): DraftValidation => {
    update((previous) => ({ ...previous, validate: true }));
    if (candidate === null) return { field: 'type' };
    if (count === 0 || count > MAX_CONTENT_LENGTH) return { field: 'content' };
    return { payload: { ...candidate, submissionId: crypto.randomUUID() } };
  };

  const submit = async (memberId: number): Promise<string | undefined> => {
    if (isSending() || received || authenticationEnded) return;
    const request = retry === null ? validateDraft() : { payload: retry };
    if ('field' in request) return request.field;
    const { payload } = request;
    const controller = new AbortController();
    activeRequest.current = controller;
    update((previous) => ({ ...previous, submission: { status: 'sending' } }));
    try {
      await submitFeedback(config, memberId, payload, controller.signal);
      if (controller.signal.aborted) return;
      update((previous) => ({ ...previous, draft: emptyDraft(), submission: { status: 'received' } }));
    } catch (error: unknown) {
      if (controller.signal.aborted) return;
      const result = getFeedbackFailure(error, failure);
      const keepRequest = result.kind === 'retry' || result.kind === 'limited';
      update((previous) => ({
        ...previous,
        draft: result.kind === 'authentication-ended' ? emptyDraft() : previous.draft,
        submission: { status: 'failed', failure: result, retry: keepRequest ? payload : null },
      }));
      return result.kind === 'edit' ? result.fields[0] : undefined;
    } finally {
      if (activeRequest.current === controller) activeRequest.current = null;
    }
  };

  return {
    draft,
    count,
    failure,
    received,
    hasDraft,
    canEdit,
    authenticationEnded,
    isSending,
    sending: submission.status === 'sending',
    submitLabel: failure?.kind === 'new' ? '새 의견 보내기' : retry === null ? '의견 보내기' : '다시 보내기',
    typeError:
      (session.validate && draft.type === null) || fields.includes('type') ? '의견 유형을 선택해 주세요.' : undefined,
    contentError:
      count > MAX_CONTENT_LENGTH
        ? '내용을 1,000자 이하로 줄여 주세요.'
        : (session.validate && count === 0) || fields.includes('content')
          ? '의견 내용을 확인해 주세요.'
          : undefined,
    fileError: fields.some((field) => field.startsWith('screenshots'))
      ? '첨부한 파일의 형식과 용량을 확인하거나 다른 파일을 선택해 주세요.'
      : undefined,
    changeType,
    changeContent,
    addScreenshots,
    removeScreenshot,
    submit,
  };
};
