import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import FeedbackPage from '@/pages/feedback/FeedbackPage';
import { ApiError } from '@/features/auth/api/apiClient';
import { submitFeedback } from '@/features/feedback/api/submitFeedback';
import { PublicConfigProvider } from '@/shared/config/PublicConfigContext';

vi.mock('@/features/auth/api/useCurrentMember', () => ({ useMember: () => ({ memberId: 17 }) }));
vi.mock('@/features/feedback/api/submitFeedback', () => ({ submitFeedback: vi.fn() }));

const receipt = { feedbackId: 12, receivedAt: '2026-12-28T07:00:00Z' };

const openPage = () =>
  render(
    <PublicConfigProvider config={{ apiBaseUrl: 'https://api.example.test' }}>
      <MemoryRouter initialEntries={['/me/feedback']}>
        <FeedbackPage />
      </MemoryRouter>
    </PublicConfigProvider>,
  );

describe('의견 보내기 화면', () => {
  beforeEach(() => {
    vi.mocked(submitFeedback).mockReset();
  });

  it('제출 중 연속 요청을 막고 실패 후 변경했어도 기존 제출 ID와 첨부로 재시도한다', async () => {
    const user = userEvent.setup();
    openPage();
    const screenshot = new File(['screenshot'], 'sample.png', { type: 'image/png' });
    await user.click(screen.getByRole('radio', { name: '오류 신고' }));
    await user.type(screen.getByRole('textbox', { name: '내용' }), '원래 의견');
    fireEvent.change(screen.getByLabelText('스크린샷 파일 선택'), { target: { files: [screenshot] } });

    let rejectFirst: (error: unknown) => void = () => {
      throw new Error('접수 요청이 시작되지 않았습니다.');
    };
    vi.mocked(submitFeedback)
      .mockImplementationOnce(
        () =>
          new Promise((_, reject) => {
            rejectFirst = reject;
          }),
      )
      .mockResolvedValueOnce(receipt);

    const button = screen.getByRole('button', { name: '의견 보내기' });
    const formId = button.getAttribute('form');
    const form = formId === null ? null : document.getElementById(formId);
    if (form === null) throw new Error('의견 작성 폼을 찾지 못했습니다.');
    fireEvent.submit(form);
    fireEvent.submit(form);
    expect(submitFeedback).toHaveBeenCalledOnce();
    expect(screen.getByRole('textbox', { name: '내용' })).toHaveAttribute('readonly');

    await act(async () => rejectFirst(new ApiError({ kind: 'network' })));
    expect(await screen.findByText('의견 접수를 확인하지 못했어요')).toBeVisible();
    expect(screen.getByText('sample.png')).toBeVisible();

    await user.clear(screen.getByRole('textbox', { name: '내용' }));
    await user.type(screen.getByRole('textbox', { name: '내용' }), '수정된 의견');
    await user.click(screen.getByRole('button', { name: '원래 의견 다시 보내기' }));
    const first = vi.mocked(submitFeedback).mock.calls[0]?.[2];
    const second = vi.mocked(submitFeedback).mock.calls[1]?.[2];
    expect(first).toMatchObject({ type: 'BUG', content: '원래 의견', screenshots: [screenshot] });
    expect(second).toEqual(first);
    expect(await screen.findByRole('heading', { name: '의견을 받았어요' })).toBeVisible();
  });

  it('미리보기를 닫고 첨부를 제거하면 메모리 주소를 해제하고 제거한 파일은 전송하지 않는다', async () => {
    const user = userEvent.setup();
    openPage();
    const screenshot = new File(['screenshot'], 'sample.png', { type: 'image/png' });
    const kept = new File(['other'], 'keep.png', { type: 'image/png' });
    fireEvent.change(screen.getByLabelText('스크린샷 파일 선택'), { target: { files: [screenshot, kept] } });
    const thumbnail = screen.getByRole('button', { name: '스크린샷 1 미리보기' });
    const selectedUrl = thumbnail.querySelector('img')?.getAttribute('src');
    await user.click(thumbnail);
    expect(screen.getByRole('dialog', { name: '스크린샷 미리보기' })).toBeVisible();
    const previewUrl = screen.getByRole('img', { name: '첨부한 스크린샷' }).getAttribute('src');
    await user.click(screen.getByRole('button', { name: '미리보기 닫기' }));
    await user.click(screen.getByRole('button', { name: '스크린샷 1 제거' }));
    expect(previewUrl).toMatch(/^blob:/);
    expect(selectedUrl).toMatch(/^blob:/);
    expect(URL.revokeObjectURL).toHaveBeenCalledWith(previewUrl);
    expect(URL.revokeObjectURL).toHaveBeenCalledWith(selectedUrl);
    expect(screen.queryByText('sample.png')).not.toBeInTheDocument();

    await user.click(screen.getByRole('radio', { name: '불편 사항' }));
    await user.type(screen.getByRole('textbox', { name: '내용' }), '남은 첨부만 보내기');
    vi.mocked(submitFeedback).mockResolvedValueOnce(receipt);
    await user.click(screen.getByRole('button', { name: '의견 보내기' }));
    await waitFor(() => {
      expect(vi.mocked(submitFeedback).mock.calls[0]?.[2].screenshots).toEqual([kept]);
    });
  });
});
