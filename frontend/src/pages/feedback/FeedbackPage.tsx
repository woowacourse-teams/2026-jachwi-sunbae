import { css } from '@emotion/css';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { type FormEvent, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';

import { useMember } from '@/features/auth/api/useCurrentMember';
import { fetchMyFeedback, submitFeedback } from '@/features/feedback/api/feedbackApi';
import { feedbackLabels, isFeedbackType, STATUS_LABELS } from '@/features/feedback/model/feedback';
import { usePublicConfig } from '@/shared/config/PublicConfigContext';
import useDocumentTitle from '@/shared/lib/hooks/useDocumentTitle';
import { MY_PATH } from '@/shared/lib/navigation/appPaths';
import { Button } from '@/shared/ui/button/Button';
import DetailHeader from '@/shared/ui/detail-header/DetailHeader';
import TextAreaField from '@/shared/ui/text-field/TextAreaField';

const FeedbackForm = ({ memberId }: { memberId: number }) => {
  const config = usePublicConfig();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const [type, setType] = useState('');
  const [content, setContent] = useState('');
  const [page, setPage] = useState(0);
  const requestId = useRef<string | null>(null);
  const submitting = useRef(false);
  const queryKey = ['myFeedback', memberId];
  const feedback = useQuery({
    queryKey: [...queryKey, page],
    queryFn: ({ signal }) => fetchMyFeedback(config, memberId, page, signal),
  });
  const submission = useMutation({
    mutationFn: (request: Parameters<typeof submitFeedback>[2]) => submitFeedback(config, memberId, request),
    onSuccess: () => {
      requestId.current = null;
      setType('');
      setContent('');
      setPage(0);
      return queryClient.invalidateQueries({ queryKey });
    },
  });

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const text = content.trim();
    if (submitting.current || !isFeedbackType(type) || text === '' || Array.from(text).length > 1000) return;
    submitting.current = true;
    requestId.current ??= crypto.randomUUID();
    try {
      await submission.mutateAsync({ submissionId: requestId.current, type, content: text });
    } catch {
      // 작성 내용을 그대로 두고 같은 식별자로 다시 보낼 수 있다.
    } finally {
      submitting.current = false;
    }
  };

  const clearSubmission = () => {
    requestId.current = null;
    submission.reset();
  };

  return (
    <main className={styles.page + ' ph-no-capture'}>
      <DetailHeader title="의견 보내기" backLabel="마이페이지로 돌아가기" onBack={() => navigate(MY_PATH)} />
      <form className={styles.section} onSubmit={submit}>
        <label>
          의견 유형
          <select
            className={styles.select}
            required
            value={type}
            disabled={submission.isPending}
            onChange={(event) => {
              setType(event.currentTarget.value);
              clearSubmission();
            }}
          >
            <option value="">선택해 주세요</option>
            {Object.entries(feedbackLabels).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </select>
        </label>
        <TextAreaField
          label="내용"
          variant="box"
          value={content}
          rows={4}
          required
          readOnly={submission.isPending}
          helpText="최대 1,000자. 주소나 연락처 같은 개인정보는 제외해 주세요."
          error={Array.from(content.trim()).length > 1000 ? '내용을 1,000자 이하로 줄여 주세요.' : undefined}
          onChange={(event) => {
            setContent(event.currentTarget.value);
            clearSubmission();
          }}
        />
        {submission.isError && <p role="alert">의견을 보내지 못했어요. 잠시 후 다시 시도해 주세요.</p>}
        {submission.isSuccess && <p role="status">의견을 받았어요.</p>}
        <Button type="submit" variant="soft" isLoading={submission.isPending}>
          의견 보내기
        </Button>
      </form>
      <section className={styles.section} aria-label="내 의견">
        <h2>내 의견</h2>
        {feedback.isPending && <p role="status">의견을 불러오는 중이에요.</p>}
        {feedback.isError && (
          <Button variant="secondary" onClick={() => void feedback.refetch()}>
            목록 다시 불러오기
          </Button>
        )}
        {feedback.data?.length === 0 && <p>{page === 0 ? '보낸 의견이 없어요.' : '더 이상 의견이 없어요.'}</p>}
        {feedback.data && feedback.data.length > 0 && (
          <ul className={styles.list}>
            {feedback.data.map((item) => (
              <li key={item.id}>
                <strong>
                  {feedbackLabels[item.type]} · {STATUS_LABELS[item.status]}
                </strong>
                <p>{item.content}</p>
                <time dateTime={item.createdAt}>{new Date(item.createdAt).toLocaleDateString('ko-KR')}</time>
              </li>
            ))}
          </ul>
        )}
        <div className={styles.pagination}>
          {page > 0 && (
            <Button variant="secondary" onClick={() => setPage(page - 1)}>
              이전
            </Button>
          )}
          {feedback.data?.length === 20 && (
            <Button variant="secondary" onClick={() => setPage(page + 1)}>
              다음
            </Button>
          )}
        </div>
      </section>
    </main>
  );
};

const FeedbackPage = () => {
  const member = useMember();
  useDocumentTitle('의견 보내기');
  return <FeedbackForm key={member.memberId} memberId={member.memberId} />;
};

const styles = {
  page: css`
    max-width: 640px;
    margin-inline: auto;
    padding-bottom: env(safe-area-inset-bottom);
  `,
  section: css`
    display: grid;
    gap: 12px;
    padding: 16px;
  `,
  select: css`
    display: block;
    width: 100%;
    min-height: 44px;
    margin-top: 8px;
    padding: 8px;
    font: inherit;
  `,
  list: css`
    display: grid;
    gap: 16px;
    padding: 0;
    list-style: none;
    p {
      white-space: pre-wrap;
      overflow-wrap: anywhere;
    }
  `,
  pagination: css`
    display: flex;
    gap: 8px;
  `,
};

export default FeedbackPage;
