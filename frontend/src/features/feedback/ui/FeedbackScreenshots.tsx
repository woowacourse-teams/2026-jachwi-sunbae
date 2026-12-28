import { css } from '@emotion/css';
import { useId, useRef, useState } from 'react';

import { focusElement } from '@/shared/lib/focus/focusElement';
import { useModalDialog } from '@/shared/lib/hooks/useModalDialog';
import { useObjectUrl } from '@/shared/lib/hooks/useObjectUrl';
import { Button } from '@/shared/ui/button/Button';
import Icon from '@/shared/ui/icon/Icon';
import IconButton from '@/shared/ui/icon-button/IconButton';

import { getScreenshotSelectionError, MAX_SCREENSHOTS, screenshotTypes } from '../model/feedback';

import { dialog } from '@/shared/ui/confirm-dialog/ConfirmDialog.styles';

export type Screenshot = { key: number; file: File };

type Props = {
  screenshots: readonly Screenshot[];
  disabled: boolean;
  serverError?: string;
  onAdd: (files: readonly File[]) => void;
  onRemove: (key: number) => void;
};

const ScreenshotImage = ({ file, className, alt }: { file: File; className: string; alt: string }) => {
  const url = useObjectUrl(file);

  return <img className={className} alt={alt} src={url} />;
};

const ScreenshotPreview = ({ file, onClose }: { file: File; onClose: () => void }) => {
  const ref = useModalDialog();
  const headingId = useId();

  return (
    <dialog
      ref={ref}
      className={dialog}
      aria-labelledby={headingId}
      onCancel={(event) => {
        event.preventDefault();
        onClose();
      }}
    >
      <div className={styles.heading}>
        <h2 id={headingId}>스크린샷 미리보기</h2>
        <IconButton label="미리보기 닫기" className={styles.iconHitArea} onClick={onClose}>
          <Icon name="close" size={20} />
        </IconButton>
      </div>
      <ScreenshotImage file={file} className={styles.fullImage} alt="첨부한 스크린샷" />
      <p className={styles.filename}>{file.name}</p>
    </dialog>
  );
};

const FeedbackScreenshots = ({ screenshots, disabled, serverError, onAdd, onRemove }: Props) => {
  const headingId = useId();
  const helpId = useId();
  const addRef = useRef<HTMLButtonElement>(null);
  const inputRef = useRef<HTMLInputElement>(null);
  const previewTrigger = useRef<HTMLElement | null>(null);
  const [preview, setPreview] = useState<File | null>(null);
  const [error, setError] = useState<string | null>(null);

  return (
    <section aria-labelledby={headingId}>
      <div className={styles.heading}>
        <h2 id={headingId}>
          스크린샷 <small>(선택)</small>
        </h2>
        <span className={styles.label} role="status" aria-label={`최대 3장 중 ${screenshots.length}장 첨부`}>
          {screenshots.length} / {MAX_SCREENSHOTS}장
        </span>
      </div>
      <div className={styles.helper} id={helpId}>
        <p>JPG, PNG, WebP · 최대 3장 · 장당 5MiB 이하</p>
        <p>
          <Icon name="info" size={15} />
          주소, 연락처, 계정 정보가 담긴 화면은 첨부 전에 가려 주세요.
        </p>
      </div>
      {screenshots.length > 0 && (
        <ul className={styles.thumbnails}>
          {screenshots.map(({ key, file }, index) => (
            <li key={key}>
              <button
                type="button"
                className={styles.thumbnail}
                aria-label={`스크린샷 ${index + 1} 미리보기`}
                disabled={disabled}
                onClick={(event) => {
                  previewTrigger.current = event.currentTarget;
                  setPreview(file);
                }}
              >
                <ScreenshotImage file={file} className={styles.thumbImage} alt="" />
              </button>
              <p className={styles.filename}>{file.name}</p>
              <button
                type="button"
                className={styles.remove}
                aria-label={`스크린샷 ${index + 1} 제거`}
                disabled={disabled}
                onClick={() => {
                  onRemove(key);
                  setError(null);
                  requestAnimationFrame(() => focusElement(addRef.current));
                }}
              >
                <Icon name="close" size={17} />
              </button>
            </li>
          ))}
        </ul>
      )}
      <input
        ref={inputRef}
        type="file"
        hidden
        aria-label="스크린샷 파일 선택"
        accept={screenshotTypes.join(',')}
        multiple
        disabled={disabled || screenshots.length === MAX_SCREENSHOTS}
        onChange={(event) => {
          const files = Array.from(event.currentTarget.files ?? []);
          event.currentTarget.value = '';
          if (disabled || files.length === 0) return;
          const selectionError = getScreenshotSelectionError(screenshots.length, files);
          setError(selectionError);
          if (selectionError === null) onAdd(files);
        }}
      />
      <Button
        ref={addRef}
        variant="secondary"
        className={styles.add}
        aria-describedby={helpId}
        disabled={disabled || screenshots.length === MAX_SCREENSHOTS}
        onClick={() => inputRef.current?.click()}
      >
        <Icon name="image" size={17} /> 스크린샷 추가
      </Button>
      {(error ?? serverError) && (
        <p className={styles.error} role="alert">
          {error ?? serverError}
        </p>
      )}
      {preview && (
        <ScreenshotPreview
          file={preview}
          onClose={() => {
            setPreview(null);
            requestAnimationFrame(() => focusElement(previewTrigger.current));
          }}
        />
      )}
    </section>
  );
};

const styles = {
  heading: css`
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: var(--space-xs);

    & h2 {
      margin: 0;
      font-size: 0.9375rem;
      font-weight: 750;
    }

    & small {
      color: var(--color-ink-soft);
      font-size: 0.75rem;
    }
  `,
  label: css`
    color: var(--color-ink-soft);
    font-size: 0.75rem;
    white-space: nowrap;
  `,
  helper: css`
    margin-top: var(--space-xs);
    color: var(--color-ink-soft);
    font-size: 0.75rem;
    line-height: 1.5;

    & p {
      margin: 0;
    }
    & p + p {
      display: flex;
      align-items: flex-start;
      gap: var(--space-xs);
      margin-top: var(--space-xs);
    }
    & svg {
      flex: none;
      margin-top: 0.1rem;
    }
  `,
  thumbnails: css`
    display: grid;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    gap: 0.5rem;
    padding: 0;
    margin: var(--space-sm) 0 0;
    list-style: none;

    & > li {
      position: relative;
      min-width: 0;
    }
  `,
  thumbnail: css`
    display: block;
    width: 100%;
    height: 5rem;
    overflow: hidden;
    padding: 0;
    border: 1px solid var(--color-muted);
    border-radius: var(--radius-sm);
    background: var(--color-surface-muted);
    cursor: pointer;
  `,
  thumbImage: css`
    display: block;
    width: 100%;
    height: 100%;
    object-fit: cover;
    object-position: top;
  `,
  remove: css`
    position: absolute;
    top: 0;
    right: 0;
    display: grid;
    min-width: 44px;
    min-height: 44px;
    place-items: center;
    padding: 0;
    border: 0;
    border-radius: var(--radius-sm);
    background: transparent;
    color: var(--color-on-action);
    cursor: pointer;

    & svg {
      box-sizing: content-box;
      padding: 0.2rem;
      border-radius: 50%;
      background: var(--color-action);
    }
  `,
  filename: css`
    overflow: hidden;
    margin: 0.25rem 0 0;
    color: var(--color-ink-soft);
    font-size: 0.75rem;
    text-overflow: ellipsis;
    white-space: nowrap;
  `,
  add: css`
    min-height: 44px;
    margin-top: var(--space-sm);
    border-color: var(--color-muted);
  `,
  fullImage: css`
    display: block;
    width: 100%;
    max-height: min(62dvh, 40rem);
    margin-top: var(--space-xs);
    border-radius: var(--radius-sm);
    background: var(--color-surface-muted);
    object-fit: contain;
  `,
  iconHitArea: css`
    width: 44px;
    height: 44px;
    flex: none;
  `,
  error: css`
    margin: var(--space-xs) 0 0;
    color: var(--color-error);
    font-size: 0.8rem;
    font-weight: 700;
  `,
};

export default FeedbackScreenshots;
