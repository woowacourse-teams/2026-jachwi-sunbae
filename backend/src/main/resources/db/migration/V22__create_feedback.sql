CREATE TABLE feedback (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    member_id BIGINT NOT NULL,
    category ENUM('BUG', 'INCONVENIENCE', 'SUGGESTION', 'OTHER') NOT NULL,
    content VARCHAR(1000) NOT NULL,
    status ENUM('NEW', 'IN_REVIEW', 'CLOSED') NOT NULL DEFAULT 'NEW',
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT fk_feedback_member FOREIGN KEY (member_id) REFERENCES members (id),
    INDEX ix_feedback_member_recent (member_id, created_at DESC, id DESC),
    INDEX ix_feedback_recent (created_at DESC, id DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
