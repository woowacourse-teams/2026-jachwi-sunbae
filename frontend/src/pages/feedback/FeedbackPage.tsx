import { css } from '@emotion/css';
import type { FormEvent } from 'react';
import { useCallback, useId, useRef, useState } from 'react';
import { useLocation } from 'react-router-dom';

import { useMember } from '@/features/auth/api/useCurrentMember';
import { submitFeedback } from '@/features/feedback/api/submitFeedback';
import {
  type FeedbackDraft,
  type FeedbackSubmission,
  type FeedbackType,
  feedbackTypes,
  isSameFeedback,
  MAX_CONTENT_LENGTH,
  normalizeFeedbackContent,
} from '@/features/feedback/model/feedback';
import { getFeedbackFailure } from '@/features/feedback/model/feedbackFailure';
import FeedbackScreenshots, { type Screenshot } from '@/features/feedback/ui/FeedbackScreenshots';
import { usePublicConfig } from '@/shared/config/PublicConfigContext';
import { focusElement } from '@/shared/lib/focus/focusElement';
import { useAbortOnUnmount } from '@/shared/lib/hooks/useAbortOnUnmount';
import useDocumentTitle from '@/shared/lib/hooks/useDocumentTitle';
import { useKeyboardInset } from '@/shared/lib/hooks/useKeyboardInset';
import { useNavigationConfirmation } from '@/shared/lib/hooks/useNavigationConfirmation';
import { MY_PATH } from '@/shared/lib/navigation/appPaths';
import useReturnNavigation from '@/shared/lib/navigation/useReturnNavigation';
import BottomActionArea from '@/shared/ui/bottom-action-area/BottomActionArea';
import { Button } from '@/shared/ui/button/Button';
import ConfirmDialog from '@/shared/ui/confirm-dialog/ConfirmDialog';
import DetailHeader from '@/shared/ui/detail-header/DetailHeader';
import Icon from '@/shared/ui/icon/Icon';
import SelectionControl from '@/shared/ui/selection-control/SelectionControl';
import TextAreaField from '@/shared/ui/text-field/TextAreaField';

const FeedbackForm = ({ memberId }: { memberId: number }) => {
  const config = usePublicConfig();
  const keyboardInset = useKeyboardInset();
  const { state }: { state: unknown } = useLocation();
  const returnToMy = useReturnNavigation({
    cameFromTarget: typeof state === 'object' && state !== null && 'fromMy' in state && state.fromMy === true,
    fallback: MY_PATH,
  });

  const id = useId();
  const typeRef = useRef<HTMLFieldSetElement>(null);
  const contentRef = useRef<HTMLTextAreaElement>(null);
  const newSubmissionRef = useRef<HTMLButtonElement>(null);
  const request = useRef<AbortController | null>(null);
  const sequence = useRef(0);
  const [type, setType] = useState<FeedbackType | null>(null);
  const [content, setContent] = useState('');
  const [screenshots, setScreenshots] = useState<Screenshot[]>([]);
  const [retry, setRetry] = useState<FeedbackSubmission | null>(null);
  const [failure, setFailure] = useState<ReturnType<typeof getFeedbackFailure> | null>(null);
  const [validate, setValidate] = useState(false);
  const [sending, setSending] = useState(false);
  const [received, setReceived] = useState(false);
  const [confirmNew, setConfirmNew] = useState(false);

  const normalized = normalizeFeedbackContent(content);
  const count = Array.from(normalized).length;
  const files = screenshots.map(({ file }) => file);
  const draft: FeedbackDraft | null = type === null ? null : { type, content: normalized, screenshots: files };
  const hasDraft = !received && (type !== null || content !== '' || screenshots.length > 0 || retry !== null);
  const isSending = useCallback(() => request.current !== null, []);
  const exit = useNavigationConfirmation(hasDraft, isSending);
  const requiresNewConfirmation = failure?.needsNewId === true && failure.fields === undefined;
  const editedAfterFailure = retry !== null && (draft === null || !isSameFeedback(draft, retry));
  const typeError =
    (validate && type === null) || failure?.fields?.includes('type') ? '의견 유형을 선택해 주세요.' : undefined;
  const contentError =
    count > MAX_CONTENT_LENGTH
      ? '내용을 1,000자 이하로 줄여 주세요.'
      : (validate && count === 0) || failure?.fields?.includes('content')
        ? '의견 내용을 확인해 주세요.'
        : undefined;
  const fileError = failure?.fields?.some((field) => field.startsWith('screenshots'))
    ? '첨부한 파일의 형식과 용량을 확인하거나 다른 파일을 선택해 주세요.'
    : undefined;

  useDocumentTitle('의견 보내기');
  useAbortOnUnmount(request);

  const clearDraft = () => {
    setContent('');
    setType(null);
    setScreenshots([]);
    setRetry(null);
  };

  const markEdited = () => {
    if (failure?.fields !== undefined) setFailure(null);
  };

  const send = async (submission: FeedbackSubmission) => {
    if (request.current !== null || received || failure?.authenticationEnded) return;
    const controller = new AbortController();
    request.current = controller;
    setSending(true);
    setFailure(null);
    try {
      await submitFeedback(config, memberId, submission, controller.signal);
      if (controller.signal.aborted) return;
      clearDraft();
      setReceived(true);
    } catch (error: unknown) {
      if (controller.signal.aborted) return;
      const result = getFeedbackFailure(error);
      setFailure(result);
      setRetry(result.canRetry ? submission : null);
      if (result.authenticationEnded) clearDraft();
      if (result.fields?.includes('type')) focusElement(typeRef.current?.querySelector('input'));
      if (result.fields?.includes('content')) focusElement(contentRef.current);
    } finally {
      if (request.current === controller) request.current = null;
      if (!controller.signal.aborted) setSending(false);
    }
  };

  const submitDraft = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (request.current !== null) return;
    if (retry !== null) {
      void send(retry);
      return;
    }
    if (requiresNewConfirmation) setConfirmNew(true);
    else startNew();
  };

  const startNew = () => {
    setValidate(true);
    if (draft === null) {
      focusElement(typeRef.current?.querySelector('input'));
    } else if (count === 0 || count > MAX_CONTENT_LENGTH) {
      focusElement(contentRef.current);
    } else {
      void send({ ...draft, submissionId: crypto.randomUUID() });
    }
  };

  const addScreenshots = (selected: readonly File[]) => {
    const additions = selected.map((file) => ({ key: sequence.current++, file }));
    setScreenshots((previous) => [...previous, ...additions]);
    markEdited();
  };

  const goBack = () => {
    if (!isSending()) returnToMy();
  };

  return (
    <section
      className={`${styles.page} ph-no-capture`}
      aria-label="의견 보내기"
      tabIndex={-1}
      ref={focusElement}
      style={{ paddingBottom: keyboardInset }}
    >
      <div className={styles.header}>
        <DetailHeader title="의견 보내기" backLabel="마이페이지로 돌아가기" onBack={goBack} />
      </div>
      {received ? (
        <>
          <div className={`${styles.scroll} ${styles.receipt}`}>
            <span className={styles.check} aria-hidden="true">
              ✓
            </span>
            <h2 ref={focusElement} tabIndex={-1}>
              의견을 받았어요
            </h2>
            <p>의견을 보내 주셔서 감사해요.</p>
          </div>
          <BottomActionArea placement="inline" className={styles.actions}>
            <Button variant="soft" size="large" onClick={returnToMy}>
              마이페이지로 돌아가기
            </Button>
          </BottomActionArea>
        </>
      ) : (
        <>
          <div className={styles.scroll}>
            <form id={id} className={styles.form} onSubmit={submitDraft} noValidate>
              <p className={styles.intro}>의견은 서비스 개선을 위해 운영팀에 전달돼요. 개별 답변은 드리지 않아요.</p>
              <fieldset
                ref={typeRef}
                className={styles.fieldset}
                aria-describedby={typeError ? `${id}-type-error` : undefined}
              >
                <legend>의견 유형</legend>
                <div className={styles.choices}>
                  {feedbackTypes.map((option) => (
                    <SelectionControl
                      key={option.value}
                      type="radio"
                      name={`${id}-type`}
                      value={option.value}
                      checked={type === option.value}
                      disabled={sending || failure?.authenticationEnded}
                      onSelect={() => {
                        setType(option.value);
                        markEdited();
                      }}
                      className={styles.choice}
                      markClassName={styles.radio}
                      mark={<span />}
                    >
                      {option.label}
                    </SelectionControl>
                  ))}
                </div>
                {typeError && (
                  <p className={styles.error} id={`${id}-type-error`} role="alert">
                    {typeError}
                  </p>
                )}
              </fieldset>
              <div className={styles.content}>
                <TextAreaField
                  ref={contentRef}
                  label="내용"
                  fieldClassName={styles.contentField}
                  variant="box"
                  value={content}
                  error={contentError}
                  required
                  readOnly={sending || failure?.authenticationEnded}
                  rows={3}
                  placeholder="어떤 화면에서 무엇이 불편했는지 알려 주세요."
                  onChange={(event) => {
                    setContent(event.currentTarget.value);
                    markEdited();
                  }}
                />
                <span className={styles.counter} aria-label={`최대 1,000자 중 ${count.toLocaleString('ko-KR')}자`}>
                  {count.toLocaleString('ko-KR')} / 1,000
                </span>
              </div>
              <FeedbackScreenshots
                screenshots={screenshots}
                disabled={sending || failure?.authenticationEnded === true}
                serverError={fileError}
                onAdd={addScreenshots}
                onRemove={(key) => {
                  setScreenshots((previous) => previous.filter((item) => item.key !== key));
                  markEdited();
                }}
              />
            </form>
          </div>
          <BottomActionArea placement="inline" className={styles.actions}>
            {failure && (
              <div className={styles.notice} role="alert">
                <Icon name="info" size={17} />
                <div>
                  <strong>{failure.title}</strong>
                  <p>{failure.description}</p>
                </div>
              </div>
            )}
            {editedAfterFailure && (
              <Button ref={newSubmissionRef} variant="secondary" disabled={sending} onClick={() => setConfirmNew(true)}>
                수정한 내용으로 새 의견 보내기
              </Button>
            )}
            {failure?.authenticationEnded ? (
              <Button variant="soft" size="large" onClick={returnToMy}>
                마이페이지로 돌아가기
              </Button>
            ) : (
              <Button
                form={id}
                type="submit"
                variant="soft"
                size="large"
                isLoading={sending}
                loadingLabel="의견 보내는 중…"
              >
                {editedAfterFailure
                  ? '원래 의견 다시 보내기'
                  : retry
                    ? '다시 보내기'
                    : requiresNewConfirmation
                      ? '새 의견 보내기'
                      : '의견 보내기'}
              </Button>
            )}
          </BottomActionArea>
        </>
      )}
      <ConfirmDialog
        isOpen={exit.isOpen}
        title="작성을 그만둘까요?"
        description="지금 나가면 작성한 내용과 첨부한 스크린샷이 사라져요."
        cancelLabel="계속 작성"
        confirmLabel="나가기"
        isConfirming={false}
        onCancel={() => exit.answer(false)}
        onConfirm={() => exit.answer(true)}
        returnFocusRef={exit.returnFocusRef}
      />
      <ConfirmDialog
        isOpen={confirmNew}
        title="수정한 내용으로 새 의견을 보낼까요?"
        description="기존 의견은 이미 접수됐을 수 있어요. 수정한 내용은 별도의 의견으로 보냅니다."
        cancelLabel="계속 작성"
        confirmLabel="새 의견 보내기"
        isConfirming={false}
        onCancel={() => setConfirmNew(false)}
        onConfirm={() => {
          setConfirmNew(false);
          startNew();
        }}
        returnFocusRef={newSubmissionRef}
      />
    </section>
  );
};

const FeedbackPage = () => {
  const member = useMember();
  return <FeedbackForm key={member.memberId} memberId={member.memberId} />;
};

const styles = {
  page: css`
    display: flex;
    flex-direction: column;
    width: 100%;
    height: 100%;
    min-height: 0;
    background: var(--color-surface);
    color: var(--color-ink);

    &:focus {
      outline: none;
    }
  `,
  header: css`
    flex: none;
    padding-inline: 0.5rem var(--space-md);
    border-bottom: 1px solid var(--color-border);
    & button {
      min-width: 44px;
      min-height: 44px;
    }
  `,
  scroll: css`
    flex: 1;
    min-height: 0;
    overflow-y: auto;
    overscroll-behavior: contain;
  `,
  form: css`
    display: grid;
    gap: var(--space-md);
    padding: var(--space-md) 1.25rem var(--space-lg);
    & p {
      overflow-wrap: anywhere;
    }
  `,
  intro: css`
    margin: 0;
    color: var(--color-ink-soft);
    font-size: 0.875rem;
    line-height: 1.5;
  `,
  fieldset: css`
    min-width: 0;
    margin: 0;
    padding: 0;
    border: 0;
    & legend {
      padding: 0;
      font-size: 0.9375rem;
      font-weight: 750;
    }
  `,
  choices: css`
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 0.5rem;
    margin-top: 0.5rem;
  `,
  choice: css`
    display: flex;
    min-height: 44px;
    align-items: center;
    gap: 0.5rem;
    padding: 0.45rem 0.625rem;
    border: 1px solid var(--color-muted);
    border-radius: var(--radius-sm);
    font-size: 0.875rem;
    overflow-wrap: anywhere;

    &[data-selected='true'] {
      background: color-mix(in srgb, var(--color-brand-blue) 15%, var(--color-surface));
      border-color: var(--color-brand-blue-ink);
      color: var(--color-memo-like-ink);
      font-weight: 750;
    }

    &:has(input:focus-visible) {
      outline: 2px solid var(--color-focus);
      outline-offset: 2px;
    }
  `,
  radio: css`
    display: grid;
    flex: none;
    width: 1rem;
    height: 1rem;
    place-items: center;
    border: 1px solid currentColor;
    border-radius: 50%;
    [data-selected='true'] & {
      border-width: 0.25rem;
    }
  `,
  content: css`
    position: relative;
  `,
  contentField: css`
    && > label {
      padding-right: 5rem;
      font-size: 0.9375rem;
      font-weight: 750;
    }
    && textarea {
      min-height: 6.75rem;
      margin-top: 0.2rem;
      border-color: var(--color-muted);
      background: var(--color-surface-muted);
      font-size: 1rem;
      resize: vertical;
    }
    && textarea::placeholder {
      color: var(--color-ink-soft);
    }
  `,
  counter: css`
    position: absolute;
    top: 0;
    right: 0;
    font-variant-numeric: tabular-nums;
    color: var(--color-ink-soft);
    font-size: 0.75rem;
  `,
  actions: css`
    && {
      flex: none;
      grid-auto-flow: row;
      margin: 0;
      padding: var(--space-sm) 1.25rem max(var(--space-md), env(safe-area-inset-bottom));
      border-top: 1px solid var(--color-border);
    }
  `,
  error: css`
    margin: var(--space-xs) 0 0;
    color: var(--color-error);
    font-size: 0.8rem;
    font-weight: 700;
  `,
  notice: css`
    display: flex;
    align-items: flex-start;
    gap: 0.625rem;
    padding: var(--space-sm);
    border-radius: var(--radius-md);
    background: var(--color-error-surface);
    color: var(--color-error);
    font-size: 0.875rem;
    & svg {
      flex: none;
    }
    & p {
      margin: 0.25rem 0 0;
      color: var(--color-ink-soft);
      font-size: 0.8rem;
    }
  `,
  receipt: css`
    padding: clamp(2.5rem, 12dvh, 6.75rem) 1.25rem var(--space-md);
    text-align: center;
    & h2 {
      margin: var(--space-md) 0 var(--space-xs);
      font-size: 1.45rem;
    }
    & p {
      margin: 0;
      color: var(--color-ink-soft);
      font-size: 0.9375rem;
    }
  `,
  check: css`
    display: grid;
    width: 3.5rem;
    height: 3.5rem;
    margin: 0 auto;
    place-items: center;
    border-radius: 50%;
    background: color-mix(in srgb, var(--color-brand-blue) 15%, var(--color-surface));
    color: var(--color-memo-like-ink);
    font-size: 1.45rem;
    font-weight: 750;
  `,
};

export default FeedbackPage;
