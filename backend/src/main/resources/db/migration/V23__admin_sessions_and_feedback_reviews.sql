CREATE TABLE admin_accounts (
    admin_id VARCHAR(48) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    code_hash CHAR(60) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    session_version BIGINT NOT NULL DEFAULT 0
) ENGINE=InnoDB;

CREATE TABLE admin_sessions (
    token_digest BINARY(32) PRIMARY KEY,
    admin_id VARCHAR(48) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    session_version BIGINT NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    idle_expires_at DATETIME(6) NOT NULL,
    CONSTRAINT fk_admin_sessions_account FOREIGN KEY (admin_id) REFERENCES admin_accounts (admin_id),
    INDEX ix_admin_sessions_idle (idle_expires_at)
) ENGINE=InnoDB;

ALTER TABLE feedback
    ADD COLUMN admin_note VARCHAR(1000) NOT NULL DEFAULT '',
    ADD COLUMN review_version BIGINT NOT NULL DEFAULT 0;

CREATE TABLE feedback_reviews (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    feedback_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    admin_id VARCHAR(48) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    previous_status ENUM('NEW', 'IN_REVIEW', 'CLOSED') NOT NULL,
    next_status ENUM('NEW', 'IN_REVIEW', 'CLOSED') NOT NULL,
    note_changed BOOLEAN NOT NULL,
    changed_at DATETIME(6) NOT NULL,
    CONSTRAINT fk_feedback_reviews_feedback FOREIGN KEY (feedback_id) REFERENCES feedback (id) ON DELETE CASCADE,
    CONSTRAINT fk_feedback_reviews_admin FOREIGN KEY (admin_id) REFERENCES admin_accounts (admin_id),
    INDEX ix_feedback_reviews_recent (feedback_id, id DESC)
) ENGINE=InnoDB;

CREATE INDEX ix_members_created_at ON members (created_at);
CREATE INDEX ix_properties_created_at ON properties (created_at);
