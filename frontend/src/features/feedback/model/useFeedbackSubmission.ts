import { useCallback, useRef, useState } from 'react';

import { usePublicConfig } from '@/shared/config/PublicConfigContext';
import { useSessionRequest } from '@/shared/lib/hooks/useSessionRequest';

import { submitFeedback } from '../api/submitFeedback';
import {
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
  { status: 'idle' } | { status: 'sending' } | { status: 'failed'; failure: Failure } | { status: 'received' };

type Draft = { type: FeedbackType | null; content: string; screenshots: Screenshot[] };

const emptyDraft = (): Draft => ({ type: null, content: '', screenshots: [] });

const screenshotError = (fields: readonly string[]) => {
  const field = fields.find((name) => name.startsWith('screenshots'));
  if (!field) return;
  const index = /^screenshots\[(\d+)\]$/.exec(field)?.[1];
  return index === undefined
    ? '첨부한 파일의 형식과 용량을 확인하거나 다른 파일을 선택해 주세요.'
    : `스크린샷 ${Number(index) + 1}의 형식과 용량을 확인하거나 다른 파일을 선택해 주세요.`;
};

export const useFeedbackSubmission = (sessionKey: string | null) => {
  const config = usePublicConfig();
  const [previousKey, setPreviousKey] = useState(sessionKey);
  const [draft, setDraft] = useState(emptyDraft);
  const [validate, setValidate] = useState(false);
  const [submission, setSubmission] = useState<SubmissionState>({ status: 'idle' });
  const nextScreenshotKey = useRef(0);
  const activeRequest = useSessionRequest(sessionKey);
  const isSending = useCallback(() => activeRequest.current !== null, [activeRequest]);

  // 회원이나 작성 경로가 바뀌면 이전 초안을 표시하기 전에 비운다. 화면 폭은 세션을 바꾸지 않는다.
  if (previousKey !== sessionKey) {
    setPreviousKey(sessionKey);
    setDraft(emptyDraft());
    setValidate(false);
    setSubmission({ status: 'idle' });
  }

  const failure = submission.status === 'failed' ? submission.failure : null;
  const fields = failure?.fields ?? [];
  const received = submission.status === 'received';
  const authenticationEnded = failure?.authenticationEnded ?? false;
  const canEdit = failure?.canEdit ?? submission.status === 'idle';

  const edit = (change: Partial<Draft>) => {
    if (isSending() || !canEdit) return;
    setDraft((previous) => ({ ...previous, ...change }));
    setSubmission({ status: 'idle' });
  };

  const addScreenshots = (files: readonly File[]) => {
    const added = files.map((file) => ({ key: nextScreenshotKey.current++, file }));
    edit({ screenshots: [...draft.screenshots, ...added] });
  };

  const normalized = normalizeFeedbackContent(draft.content);
  const count = Array.from(normalized).length;
  const hasDraft = draft.type !== null || draft.content !== '' || draft.screenshots.length > 0;

  const typeError = (validate && draft.type === null) || fields.includes('type');
  const contentError = (validate && count === 0) || fields.includes('content');

  const validateDraft = (): DraftValidation => {
    setValidate(true);
    if (draft.type === null) return { field: 'type' };
    if (count === 0 || count > MAX_CONTENT_LENGTH) return { field: 'content' };
    return {
      payload: {
        submissionId: crypto.randomUUID(),
        type: draft.type,
        content: normalized,
        screenshots: draft.screenshots.map(({ file }) => file),
      },
    };
  };

  const submit = async (memberId: number): Promise<string | undefined> => {
    if (isSending() || received || authenticationEnded) return;
    const request = failure?.retry ? { payload: failure.retry } : validateDraft();
    if ('field' in request) return request.field;
    const { payload } = request;
    const controller = new AbortController();
    activeRequest.current = controller;
    setSubmission({ status: 'sending' });
    try {
      await submitFeedback(config, memberId, payload, controller.signal);
      if (controller.signal.aborted) return;
      setDraft(emptyDraft());
      setSubmission({ status: 'received' });
    } catch (error: unknown) {
      if (controller.signal.aborted) return;
      const result = getFeedbackFailure(error, failure, payload);
      if (result.authenticationEnded) {
        setDraft(emptyDraft());
        setValidate(false);
      }
      setSubmission({ status: 'failed', failure: result });
      return result.fields?.[0];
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
    submitLabel: failure?.submitLabel ?? '의견 보내기',
    typeError: typeError ? '의견 유형을 선택해 주세요.' : undefined,
    contentError:
      count > MAX_CONTENT_LENGTH
        ? '내용을 1,000자 이하로 줄여 주세요.'
        : contentError
          ? '의견 내용을 확인해 주세요.'
          : undefined,
    fileError: screenshotError(fields),
    changeType: (type: FeedbackType) => edit({ type }),
    changeContent: (content: string) => edit({ content }),
    addScreenshots,
    removeScreenshot: (key: number) => edit({ screenshots: draft.screenshots.filter((item) => item.key !== key) }),
    submit,
  };
};
