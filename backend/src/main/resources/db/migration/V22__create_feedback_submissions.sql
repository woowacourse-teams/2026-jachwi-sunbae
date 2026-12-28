CREATE TABLE feedback_submissions (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    member_id BIGINT NOT NULL,
    submission_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_fingerprint BINARY(32) NULL,
    last_attempt_no INT UNSIGNED NOT NULL DEFAULT 0,
    state VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    category VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
    content VARCHAR(1000) NULL,
    review_state VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
    received_at DATETIME(6) NULL,
    expires_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_feedback_submission_id UNIQUE (submission_id),
    CONSTRAINT fk_feedback_member FOREIGN KEY (member_id) REFERENCES members (id),
    CONSTRAINT ck_feedback_category CHECK (category IN ('BUG', 'INCONVENIENCE', 'SUGGESTION', 'OTHER')),
    CONSTRAINT ck_feedback_content CHECK (CHAR_LENGTH(content) BETWEEN 1 AND 1000),
    CONSTRAINT ck_feedback_review CHECK (review_state IN ('NEW', 'IN_REVIEW', 'CLOSED')),
    CONSTRAINT ck_feedback_state CHECK (
        (state = 'PENDING' AND request_fingerprint IS NOT NULL AND category IS NULL AND content IS NULL
            AND review_state IS NULL AND received_at IS NULL AND expires_at IS NULL)
        OR
        (state = 'RECEIVED' AND request_fingerprint IS NOT NULL AND category IS NOT NULL AND content IS NOT NULL
            AND review_state IS NOT NULL AND received_at IS NOT NULL AND expires_at IS NOT NULL
            AND expires_at > received_at)
        OR
        (state = 'HIDDEN' AND request_fingerprint IS NULL AND category IS NULL AND content IS NULL
            AND review_state IS NULL AND expires_at IS NULL)
    ),
    INDEX ix_feedback_member_state (member_id, state, id),
    INDEX ix_feedback_expiration (state, expires_at, id),
    INDEX ix_feedback_admin_recent (state, received_at DESC, id DESC),
    INDEX ix_feedback_pending (state, updated_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE feedback_upload_attempts (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    feedback_id BIGINT NOT NULL,
    attempt_no INT UNSIGNED NOT NULL,
    state VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    lease_until DATETIME(6) NULL,
    cleanup_after DATETIME(6) NULL,
    cleanup_failures INT UNSIGNED NOT NULL DEFAULT 0,
    exclusive_feedback_id BIGINT AS (
        CASE WHEN state IN ('WRITING', 'COMMITTED') THEN feedback_id ELSE NULL END
    ) STORED,
    CONSTRAINT fk_feedback_attempt_submission FOREIGN KEY (feedback_id) REFERENCES feedback_submissions (id),
    CONSTRAINT uk_feedback_attempt_no UNIQUE (feedback_id, attempt_no),
    CONSTRAINT uk_feedback_one_active_attempt UNIQUE (exclusive_feedback_id),
    CONSTRAINT ck_feedback_attempt_no CHECK (attempt_no > 0),
    CONSTRAINT ck_feedback_attempt_state CHECK (
        (state = 'WRITING' AND lease_until IS NOT NULL AND cleanup_after IS NULL)
        OR (state = 'COMMITTED' AND lease_until IS NULL AND cleanup_after IS NULL)
        OR (state = 'PURGE_PENDING' AND lease_until IS NULL AND cleanup_after IS NOT NULL)
    ),
    INDEX ix_feedback_attempt_claim (state, lease_until, id),
    INDEX ix_feedback_attempt_cleanup (state, cleanup_after, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE feedback_attachments (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    attempt_id BIGINT NOT NULL,
    position TINYINT UNSIGNED NOT NULL,
    media_type VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    byte_size INT UNSIGNED NOT NULL,
    storage_key VARCHAR(160) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    CONSTRAINT fk_feedback_attachment_attempt FOREIGN KEY (attempt_id) REFERENCES feedback_upload_attempts (id),
    CONSTRAINT uk_feedback_attachment_position UNIQUE (attempt_id, position),
    CONSTRAINT uk_feedback_attachment_key UNIQUE (storage_key),
    CONSTRAINT ck_feedback_attachment_position CHECK (position BETWEEN 1 AND 3),
    CONSTRAINT ck_feedback_attachment_media_type CHECK (media_type IN ('image/jpeg', 'image/png', 'image/webp')),
    CONSTRAINT ck_feedback_attachment_size CHECK (byte_size BETWEEN 1 AND 5242880)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE feedback_daily_quotas (
    member_id BIGINT NOT NULL,
    quota_date DATE NOT NULL,
    received_count TINYINT UNSIGNED NOT NULL DEFAULT 0,
    PRIMARY KEY (member_id, quota_date),
    CONSTRAINT fk_feedback_quota_member FOREIGN KEY (member_id) REFERENCES members (id),
    CONSTRAINT ck_feedback_quota_count CHECK (received_count BETWEEN 0 AND 5),
    INDEX ix_feedback_quota_expiration (quota_date, member_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
