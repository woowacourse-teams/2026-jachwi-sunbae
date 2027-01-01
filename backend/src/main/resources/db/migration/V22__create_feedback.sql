CREATE TABLE feedback (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    member_id BIGINT NOT NULL,
    submission_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_fingerprint BINARY(32) NULL,
    category ENUM('BUG', 'INCONVENIENCE', 'SUGGESTION', 'OTHER') NULL,
    content VARCHAR(1000) NULL,
    status ENUM('PENDING', 'NEW', 'IN_REVIEW', 'CLOSED', 'HIDDEN') NOT NULL,
    upload_no INT UNSIGNED NOT NULL DEFAULT 0,
    upload_until DATETIME(6) NULL,
    received_at DATETIME(6) NULL,
    expires_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_feedback_submission_id UNIQUE (submission_id),
    CONSTRAINT fk_feedback_member FOREIGN KEY (member_id) REFERENCES members (id),
    CONSTRAINT ck_feedback_content CHECK (CHAR_LENGTH(content) BETWEEN 1 AND 1000),
    CONSTRAINT ck_feedback_received CHECK (
        (status IN ('NEW', 'IN_REVIEW', 'CLOSED') AND category IS NOT NULL AND content IS NOT NULL
            AND request_fingerprint IS NOT NULL AND received_at IS NOT NULL AND expires_at IS NOT NULL
            AND expires_at > received_at AND upload_until IS NULL)
        OR (status = 'PENDING' AND request_fingerprint IS NOT NULL AND category IS NULL AND content IS NULL
            AND received_at IS NULL AND expires_at IS NULL)
        OR (status = 'HIDDEN' AND request_fingerprint IS NULL AND category IS NULL AND content IS NULL
            AND expires_at IS NULL AND upload_until IS NULL)
    ),
    INDEX ix_feedback_daily (member_id, received_at),
    INDEX ix_feedback_expiration (expires_at, id),
    INDEX ix_feedback_status (status, updated_at, id),
    INDEX ix_feedback_recent (received_at DESC, id DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE feedback_attachment (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    feedback_id BIGINT NOT NULL,
    upload_no INT UNSIGNED NOT NULL,
    position TINYINT UNSIGNED NOT NULL,
    media_type VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    byte_size INT UNSIGNED NOT NULL,
    storage_key VARCHAR(160) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    cleanup_after DATETIME(6) NULL,
    cleanup_failures INT UNSIGNED NOT NULL DEFAULT 0,
    CONSTRAINT fk_feedback_attachment FOREIGN KEY (feedback_id) REFERENCES feedback (id),
    CONSTRAINT uk_feedback_file UNIQUE (feedback_id, upload_no, position),
    CONSTRAINT uk_feedback_attachment_key UNIQUE (storage_key),
    CONSTRAINT ck_feedback_attachment_position CHECK (position BETWEEN 1 AND 3),
    CONSTRAINT ck_feedback_attachment_media_type CHECK (media_type IN ('image/jpeg', 'image/png', 'image/webp')),
    CONSTRAINT ck_feedback_attachment_size CHECK (byte_size BETWEEN 1 AND 5242880),
    INDEX ix_feedback_cleanup (cleanup_after, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
