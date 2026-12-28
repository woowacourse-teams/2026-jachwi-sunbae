export const feedbackTypes = [
  { value: 'BUG', label: '오류 신고' },
  { value: 'INCONVENIENCE', label: '불편 사항' },
  { value: 'SUGGESTION', label: '기능 제안' },
  { value: 'OTHER', label: '기타' },
] as const;

export type FeedbackType = (typeof feedbackTypes)[number]['value'];

export type Screenshot = { key: number; file: File };

export type FeedbackDraft = {
  type: FeedbackType;
  content: string;
  screenshots: readonly File[];
};

export type FeedbackSubmission = FeedbackDraft & { submissionId: string };

export const MAX_SCREENSHOTS = 3;
export const MAX_SCREENSHOT_BYTES = 5 * 1024 * 1024;
export const MAX_CONTENT_LENGTH = 1_000;
export const screenshotTypes = ['image/jpeg', 'image/png', 'image/webp'] as const;

export const normalizeFeedbackContent = (value: string) =>
  value.replace(/\r\n?/g, '\n').replace(/^\p{White_Space}+|\p{White_Space}+$/gu, '');

export const isSameFeedback = (left: FeedbackDraft, right: FeedbackDraft) =>
  left.type === right.type &&
  left.content === right.content &&
  left.screenshots.length === right.screenshots.length &&
  left.screenshots.every((file, index) => file === right.screenshots[index]);

export const getScreenshotSelectionError = (existing: number, selected: readonly File[]) => {
  if (existing + selected.length > MAX_SCREENSHOTS) return '스크린샷은 최대 3장까지 첨부할 수 있어요.';
  if (selected.some((file) => file.size === 0 || file.size > MAX_SCREENSHOT_BYTES))
    return '파일은 한 장당 5MiB 이하의 비어 있지 않은 이미지를 선택해 주세요.';
  if (
    selected.some((file) =>
      file.type === ''
        ? !/\.(?:jpe?g|png|webp)$/i.test(file.name)
        : !screenshotTypes.some((type) => type === file.type),
    )
  )
    return 'JPG, PNG, WebP 이미지 파일을 선택해 주세요.';
  return null;
};
