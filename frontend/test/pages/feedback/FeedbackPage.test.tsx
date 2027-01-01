import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import FeedbackPage from '@/pages/feedback/FeedbackPage';
import { ApiError } from '@/features/auth/api/apiClient';
import { submitFeedback } from '@/features/feedback/api/submitFeedback';
import { FeedbackSessionProvider } from '@/features/feedback/model/FeedbackSessionContext';
import { PublicConfigProvider } from '@/shared/config/PublicConfigContext';

const auth = vi.hoisted(() => ({ memberId: 17 }));
vi.mock('@/features/auth/api/useCurrentMember', () => ({ useMember: () => auth }));
vi.mock('@/features/auth/model/useAuthentication', () => ({ useAuthentication: () => ({ session: auth }) }));
vi.mock('@/features/feedback/api/submitFeedback', () => ({ submitFeedback: vi.fn() }));

const receipt = { feedbackId: 12, receivedAt: '2026-12-28T07:00:00Z' };

const pageInLayout = (layout = 'mobile') => (
  <PublicConfigProvider config={{ apiBaseUrl: 'https://api.example.test' }}>
    <MemoryRouter initialEntries={['/me/feedback']}>
      <FeedbackSessionProvider enabled>
        <div key={layout}>
          <FeedbackPage />
        </div>
      </FeedbackSessionProvider>
    </MemoryRouter>
  </PublicConfigProvider>
);

const openPage = () => render(pageInLayout());

const delayReceipt = () => {
  let finish: (result: typeof receipt) => void = () => {
    throw new Error('접수 요청이 시작되지 않았습니다.');
  };
  vi.mocked(submitFeedback).mockImplementationOnce(
    () =>
      new Promise((resolve) => {
        finish = resolve;
      }),
  );
  return (result: typeof receipt) => finish(result);
};

describe('의견 보내기 화면', () => {
  beforeEach(() => {
    auth.memberId = 17;
    vi.mocked(submitFeedback).mockReset();
  });

  it('연속 제출을 막고 접수 결과를 모르면 같은 내용과 첨부를 버튼 하나로 재시도한다', async () => {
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

    expect(screen.getByRole('textbox', { name: '내용' })).toHaveAttribute('readonly');
    expect(screen.getByRole('radio', { name: '불편 사항' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '스크린샷 1 제거' })).toBeDisabled();
    expect(screen.getAllByRole('button', { name: /보내기/ })).toHaveLength(1);
    await user.click(screen.getByRole('button', { name: '다시 보내기' }));
    const first = vi.mocked(submitFeedback).mock.calls[0]?.[2];
    const second = vi.mocked(submitFeedback).mock.calls[1]?.[2];
    expect(first).toMatchObject({ type: 'BUG', content: '원래 의견', screenshots: [screenshot] });
    expect(second).toEqual(first);
    expect(await screen.findByRole('heading', { name: '의견을 받았어요' })).toBeVisible();
  });

  it('첫 요청이 제한되면 대기 시간을 안내하고 초안을 수정하면 새 ID를 사용한다', async () => {
    const user = userEvent.setup();
    openPage();
    vi.mocked(submitFeedback)
      .mockRejectedValueOnce(
        new ApiError({ kind: 'server', code: 'FEEDBACK_REQUEST_LIMIT_EXCEEDED', status: 429, retryAfterSeconds: 5 }),
      )
      .mockResolvedValueOnce(receipt);
    await user.click(screen.getByRole('radio', { name: '기타' }));
    const content = screen.getByRole('textbox', { name: '내용' });
    await user.type(content, '수정 전');
    await user.click(screen.getByRole('button', { name: '의견 보내기' }));

    expect(await screen.findByText('5초 후에 다시 보낼 수 있어요.')).toBeVisible();
    expect(content).not.toHaveAttribute('readonly');
    await user.clear(content);
    await user.type(content, '수정 후');
    await user.click(screen.getByRole('button', { name: '의견 보내기' }));
    const [first, second] = vi.mocked(submitFeedback).mock.calls;
    expect(second?.[2].content).toBe('수정 후');
    expect(second?.[2].submissionId).not.toBe(first?.[2].submissionId);
  });

  it('응답 유실 뒤 재시도가 요청 제한에 걸려도 같은 제출을 유지한다', async () => {
    const user = userEvent.setup();
    openPage();
    vi.mocked(submitFeedback)
      .mockRejectedValueOnce(new ApiError({ kind: 'network' }))
      .mockRejectedValueOnce(new ApiError({ kind: 'server', status: 429, code: 'FEEDBACK_REQUEST_LIMIT_EXCEEDED' }))
      .mockResolvedValueOnce(receipt);
    await user.click(screen.getByRole('radio', { name: '기타' }));
    await user.type(screen.getByRole('textbox', { name: '내용' }), '확인할 의견');
    const screenshot = new File(['capture'], 'retry.png', { type: 'image/png' });
    fireEvent.change(screen.getByLabelText('스크린샷 파일 선택'), { target: { files: [screenshot] } });
    await user.click(screen.getByRole('button', { name: '의견 보내기' }));
    await user.click(screen.getByRole('button', { name: '다시 보내기' }));

    expect(screen.getByRole('textbox', { name: '내용' })).toHaveAttribute('readonly');
    await user.click(screen.getByRole('button', { name: '다시 보내기' }));
    const [first, second, third] = vi.mocked(submitFeedback).mock.calls;
    expect(first?.[2].screenshots).toEqual([screenshot]);
    expect(second?.[2]).toEqual(first?.[2]);
    expect(third?.[2]).toEqual(first?.[2]);
  });

  it('인증이 종료되면 초안과 첨부를 지우고 마이페이지 복귀만 허용한다', async () => {
    const user = userEvent.setup();
    openPage();
    vi.mocked(submitFeedback).mockRejectedValueOnce(new ApiError({ kind: 'authentication-ended' }));
    await user.click(screen.getByRole('radio', { name: '기타' }));
    await user.type(screen.getByRole('textbox', { name: '내용' }), '삭제할 의견');
    const screenshot = new File(['capture'], 'private.png', { type: 'image/png' });
    fireEvent.change(screen.getByLabelText('스크린샷 파일 선택'), { target: { files: [screenshot] } });
    await user.click(screen.getByRole('button', { name: '의견 보내기' }));

    expect(screen.getByRole('textbox', { name: '내용' })).toHaveValue('');
    expect(screen.queryByText('private.png')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /보내기/ })).not.toBeInTheDocument();
    expect(screen.getByText('마이페이지로 돌아가기').closest('button')).toBeEnabled();
  });

  it('사용할 수 없는 제출 ID는 새 의견으로 보낼 때 교체한다', async () => {
    const user = userEvent.setup();
    openPage();
    vi.mocked(submitFeedback)
      .mockRejectedValueOnce(new ApiError({ kind: 'server', status: 404, code: 'FEEDBACK_NOT_AVAILABLE' }))
      .mockResolvedValueOnce(receipt);
    await user.click(screen.getByRole('radio', { name: '기타' }));
    await user.type(screen.getByRole('textbox', { name: '내용' }), '유지할 의견');
    await user.click(screen.getByRole('button', { name: '의견 보내기' }));

    expect(screen.queryByRole('button', { name: '다시 보내기' })).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '새 의견 보내기' }));
    const [first, second] = vi.mocked(submitFeedback).mock.calls;
    expect(second?.[2].content).toBe('유지할 의견');
    expect(second?.[2].submissionId).not.toBe(first?.[2].submissionId);
  });

  it('서버가 첨부를 거절하면 수정한 요청에 새 제출 ID를 사용한다', async () => {
    const user = userEvent.setup();
    openPage();
    const kept = new File(['valid'], 'valid.png', { type: 'image/png' });
    const screenshot = new File(['invalid'], 'invalid.png', { type: 'image/png' });
    await user.click(screen.getByRole('radio', { name: '오류 신고' }));
    await user.type(screen.getByRole('textbox', { name: '내용' }), '첨부가 거절된 의견');
    fireEvent.change(screen.getByLabelText('스크린샷 파일 선택'), { target: { files: [kept, screenshot] } });
    vi.mocked(submitFeedback)
      .mockRejectedValueOnce(
        new ApiError({
          kind: 'server',
          status: 400,
          code: 'FEEDBACK_INVALID_ATTACHMENT',
          invalidFields: ['screenshots[1]'],
        }),
      )
      .mockResolvedValueOnce(receipt);

    await user.click(screen.getByRole('button', { name: '의견 보내기' }));
    expect(await screen.findByText('스크린샷 2의 형식과 용량을 확인하거나 다른 파일을 선택해 주세요.')).toBeVisible();
    await user.click(screen.getByRole('button', { name: '스크린샷 2 제거' }));
    await user.click(screen.getByRole('button', { name: '의견 보내기' }));

    const first = vi.mocked(submitFeedback).mock.calls[0]?.[2];
    const second = vi.mocked(submitFeedback).mock.calls[1]?.[2];
    expect(first?.screenshots).toEqual([kept, screenshot]);
    expect(second).toMatchObject({ content: '첨부가 거절된 의견', screenshots: [kept] });
    expect(second?.submissionId).not.toBe(first?.submissionId);
    expect(await screen.findByRole('heading', { name: '의견을 받았어요' })).toBeVisible();
  });

  it('회원 전환 시 진행 중인 요청을 취소하고 늦은 응답이 새 회원의 초안을 바꾸지 않는다', async () => {
    const user = userEvent.setup();
    const { rerender } = openPage();
    const finish = delayReceipt();
    await user.click(screen.getByRole('radio', { name: '기타' }));
    await user.type(screen.getByRole('textbox', { name: '내용' }), '이전 회원의 내용');
    const file = new File(['capture'], 'before.png', { type: 'image/png' });
    fireEvent.change(screen.getByLabelText('스크린샷 파일 선택'), { target: { files: [file] } });
    await user.click(screen.getByRole('button', { name: '의견 보내기' }));
    const request = vi.mocked(submitFeedback).mock.calls[0];

    auth.memberId = 18;
    rerender(pageInLayout());
    expect(request?.[3].aborted).toBe(true);
    expect(screen.getByRole('textbox', { name: '내용' })).toHaveValue('');
    expect(screen.queryByText('before.png')).not.toBeInTheDocument();
    await user.type(screen.getByRole('textbox', { name: '내용' }), '새 회원의 내용');
    await act(async () => finish(receipt));
    expect(screen.getByRole('textbox', { name: '내용' })).toHaveValue('새 회원의 내용');
    expect(screen.queryByText('의견을 받았어요')).not.toBeInTheDocument();
  });

  it('레이아웃이 교체되거나 제출 중에 폼이 다시 그려져도 같은 작성 세션을 유지한다', async () => {
    const user = userEvent.setup();
    const { rerender } = openPage();
    const screenshot = new File(['capture'], 'layout.png', { type: 'image/png' });
    await user.click(screen.getByRole('radio', { name: '불편 사항' }));
    await user.type(screen.getByRole('textbox', { name: '내용' }), '레이아웃 변경 중 유지할 의견');
    fireEvent.change(screen.getByLabelText('스크린샷 파일 선택'), { target: { files: [screenshot] } });

    rerender(pageInLayout('desktop'));
    expect(screen.getByRole('radio', { name: '불편 사항' })).toBeChecked();
    expect(screen.getByRole('textbox', { name: '내용' })).toHaveValue('레이아웃 변경 중 유지할 의견');
    expect(screen.getByText('layout.png')).toBeVisible();

    const finish = delayReceipt();
    await user.click(screen.getByRole('button', { name: '의견 보내기' }));
    const request = vi.mocked(submitFeedback).mock.calls[0];
    expect(request?.[2].screenshots).toEqual([screenshot]);

    rerender(pageInLayout('mobile'));
    expect(request?.[3].aborted).toBe(false);
    expect(screen.getByRole('textbox', { name: '내용' })).toHaveAttribute('readonly');
    await act(async () => finish(receipt));
    expect(await screen.findByRole('heading', { name: '의견을 받았어요' })).toBeVisible();
    expect(submitFeedback).toHaveBeenCalledOnce();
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
