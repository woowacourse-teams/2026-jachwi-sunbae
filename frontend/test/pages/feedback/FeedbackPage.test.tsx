import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, expect, it, vi } from 'vitest';

import FeedbackPage from '@/pages/feedback/FeedbackPage';
import { fetchMyFeedback, submitFeedback } from '@/features/feedback/api/feedbackApi';
import { PublicConfigProvider } from '@/shared/config/PublicConfigContext';

vi.mock('@/features/auth/api/useCurrentMember', () => ({ useMember: () => ({ memberId: 17 }) }));
vi.mock('@/features/feedback/api/feedbackApi', () => ({ fetchMyFeedback: vi.fn(), submitFeedback: vi.fn() }));

const openPage = () => {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <PublicConfigProvider config={{ apiBaseUrl: 'https://api.example.test' }}>
        <MemoryRouter>
          <FeedbackPage />
        </MemoryRouter>
      </PublicConfigProvider>
    </QueryClientProvider>,
  );
};

beforeEach(() => {
  vi.resetAllMocks();
  vi.mocked(fetchMyFeedback).mockResolvedValue([]);
});

it('의견을 접수하고 내 목록에서 처리 상태를 확인한다', async () => {
  const user = userEvent.setup();
  vi.mocked(submitFeedback).mockImplementation(async (_, __, request) => {
    vi.mocked(fetchMyFeedback).mockResolvedValue([
      {
        id: request.submissionId,
        type: 'BUG',
        content: request.content,
        status: 'IN_REVIEW',
        createdAt: '2026-12-28T07:00:00Z',
      },
    ]);
    return request.submissionId;
  });
  openPage();
  await user.selectOptions(screen.getByLabelText('의견 유형'), 'BUG');
  await user.type(screen.getByRole('textbox', { name: '내용' }), '지도가 안 보여요');
  await user.click(screen.getByRole('button', { name: '의견 보내기' }));
  expect(await screen.findByText('의견을 받았어요.')).toBeVisible();
  expect(await screen.findByText('오류 신고 · 검토 중')).toBeVisible();
  expect(screen.getByText('지도가 안 보여요')).toBeVisible();
});

it('접수 여부가 불확실하면 같은 식별자로 재시도한다', async () => {
  const user = userEvent.setup();
  vi.mocked(submitFeedback)
    .mockRejectedValueOnce(new Error('network'))
    .mockImplementationOnce(async (_, __, request) => request.submissionId);
  openPage();
  await user.selectOptions(screen.getByLabelText('의견 유형'), 'OTHER');
  await user.type(screen.getByRole('textbox', { name: '내용' }), '다시 보낼 의견');
  await user.click(screen.getByRole('button', { name: '의견 보내기' }));
  expect(await screen.findByRole('alert')).toBeVisible();
  await user.click(screen.getByRole('button', { name: '의견 보내기' }));
  expect(await screen.findByText('의견을 받았어요.')).toBeVisible();
  expect(vi.mocked(submitFeedback).mock.calls[1]?.[2]).toEqual(vi.mocked(submitFeedback).mock.calls[0]?.[2]);
});
