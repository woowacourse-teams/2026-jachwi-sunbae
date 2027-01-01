-- V22에서 생성된 의견 ID와 S3 경로는 그대로 유지한다.
RENAME TABLE feedback_submissions TO feedback, feedback_attachments TO feedback_attachment;

ALTER TABLE feedback
    DROP CHECK ck_feedback_state,
    DROP CHECK ck_feedback_review,
    DROP CHECK ck_feedback_category,
    ADD INDEX ix_feedback_daily (member_id, received_at),
    DROP INDEX ix_feedback_member_state,
    DROP INDEX ix_feedback_expiration,
    DROP INDEX ix_feedback_admin_recent,
    DROP INDEX ix_feedback_pending,
    CHANGE last_attempt_no upload_no INT UNSIGNED NOT NULL DEFAULT 0,
    ADD upload_until DATETIME(6) NULL,
    ADD status ENUM('PENDING', 'NEW', 'IN_REVIEW', 'CLOSED', 'HIDDEN') NULL;

UPDATE feedback f
LEFT JOIN feedback_upload_attempts a ON a.feedback_id = f.id AND a.state = 'WRITING'
SET f.status = IF(f.state = 'RECEIVED', f.review_state, f.state),
    f.upload_until = a.lease_until;

ALTER TABLE feedback
    DROP COLUMN state,
    DROP COLUMN review_state,
    MODIFY status ENUM('PENDING', 'NEW', 'IN_REVIEW', 'CLOSED', 'HIDDEN') NOT NULL,
    MODIFY category ENUM('BUG', 'INCONVENIENCE', 'SUGGESTION', 'OTHER') NULL,
    ADD CONSTRAINT ck_feedback_received CHECK (
        (status IN ('NEW', 'IN_REVIEW', 'CLOSED') AND category IS NOT NULL AND content IS NOT NULL
            AND request_fingerprint IS NOT NULL AND received_at IS NOT NULL AND expires_at IS NOT NULL
            AND expires_at > received_at AND upload_until IS NULL)
        OR (status = 'PENDING' AND request_fingerprint IS NOT NULL AND category IS NULL AND content IS NULL
            AND received_at IS NULL AND expires_at IS NULL)
        OR (status = 'HIDDEN' AND request_fingerprint IS NULL AND category IS NULL AND content IS NULL
            AND expires_at IS NULL AND upload_until IS NULL)
    ),
    ADD INDEX ix_feedback_expiration (expires_at, id),
    ADD INDEX ix_feedback_status (status, updated_at, id),
    ADD INDEX ix_feedback_recent (received_at DESC, id DESC);

ALTER TABLE feedback_attachment
    ADD feedback_id BIGINT NULL,
    ADD upload_no INT UNSIGNED NULL,
    ADD cleanup_after DATETIME(6) NULL,
    ADD cleanup_failures INT UNSIGNED NOT NULL DEFAULT 0;

-- 접수 완료된 첨부만 삭제 일정이 없다. 중단된 업로드에는 기존 유예 시간을 적용한다.
UPDATE feedback_attachment f
JOIN feedback_upload_attempts a ON a.id = f.attempt_id
SET f.feedback_id = a.feedback_id,
    f.upload_no = a.attempt_no,
    f.cleanup_after = COALESCE(a.cleanup_after, DATE_ADD(a.lease_until, INTERVAL 10 MINUTE)),
    f.cleanup_failures = a.cleanup_failures;

ALTER TABLE feedback_attachment
    DROP FOREIGN KEY fk_feedback_attachment_attempt,
    DROP INDEX uk_feedback_attachment_position,
    DROP COLUMN attempt_id,
    MODIFY feedback_id BIGINT NOT NULL,
    MODIFY upload_no INT UNSIGNED NOT NULL,
    ADD CONSTRAINT fk_feedback_attachment FOREIGN KEY (feedback_id) REFERENCES feedback (id),
    ADD CONSTRAINT uk_feedback_file UNIQUE (feedback_id, upload_no, position),
    ADD INDEX ix_feedback_cleanup (cleanup_after, id);

-- 회원별 일일 한도는 접수 시각으로 집계한다.
DROP TABLE feedback_upload_attempts, feedback_daily_quotas;
