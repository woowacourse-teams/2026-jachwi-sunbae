package com.jachwisunbae.feedback.repository;

import com.jachwisunbae.feedback.domain.FeedbackAttachment;
import com.jachwisunbae.feedback.domain.FeedbackUploadAttempt;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class FeedbackAttachmentRepository {

    private static final String QUEUE_HIDDEN_ATTACHMENTS = """
            UPDATE feedback_upload_attempts
            SET cleanup_after = DATE_ADD(GREATEST(COALESCE(lease_until, ?), ?), INTERVAL ? SECOND),
                state = 'PURGE_PENDING', lease_until = NULL
            WHERE state IN ('WRITING', 'COMMITTED')
                AND feedback_id IN (SELECT id FROM feedback_submissions WHERE state = 'HIDDEN'
            """;

    private final JdbcTemplate jdbc;

    public FeedbackAttachmentRepository(final JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<FeedbackUploadAttempt> lockWritingAttempt(final long feedbackId) {
        return jdbc.query("""
                SELECT id, attempt_no, lease_until FROM feedback_upload_attempts
                WHERE exclusive_feedback_id = ? AND state = 'WRITING' FOR UPDATE
                """, (rs, row) -> new FeedbackUploadAttempt(rs.getLong(1), rs.getInt(2),
                rs.getObject(3, LocalDateTime.class)), feedbackId).stream().findFirst();
    }

    public FeedbackUploadAttempt reserveUpload(final long feedbackId, final int number, final LocalDateTime now,
                                               final LocalDateTime leaseUntil) {
        jdbc.update("UPDATE feedback_submissions SET last_attempt_no = ?, updated_at = ? WHERE id = ?",
                number, now, feedbackId);
        var key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO feedback_upload_attempts (feedback_id, attempt_no, state, lease_until)
                    VALUES (?, ?, 'WRITING', ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, feedbackId);
            statement.setInt(2, number);
            statement.setObject(3, leaseUntil);
            return statement;
        }, key);
        Number id = key.getKey();
        if (id == null) {
            throw new IllegalStateException("첨부 업로드 시도 ID가 생성되지 않았습니다.");
        }
        return new FeedbackUploadAttempt(id.longValue(), number, leaseUntil);
    }

    public void insertAttachments(final long attemptId, final List<FeedbackAttachment> files) {
        for (int index = 0; index < files.size(); index++) {
            FeedbackAttachment file = files.get(index);
            jdbc.update("""
                    INSERT INTO feedback_attachments (attempt_id, position, media_type, byte_size, storage_key)
                    VALUES (?, ?, ?, ?, ?)
                    """, attemptId, index + 1, file.mediaType(), file.size(), file.key());
        }
    }

    public void markAttemptCommitted(final long attemptId) {
        jdbc.update("""
                UPDATE feedback_upload_attempts SET state = 'COMMITTED', lease_until = NULL WHERE id = ?
                """, attemptId);
    }

    public void abandon(final long attemptId, final LocalDateTime cleanupAfter) {
        jdbc.update("""
                UPDATE feedback_upload_attempts SET state = 'PURGE_PENDING', lease_until = NULL, cleanup_after = ?
                WHERE id = ? AND state = 'WRITING'
                """, cleanupAfter, attemptId);
    }

    public void expireAttempts(final LocalDateTime now, final LocalDateTime cleanupAfter) {
        jdbc.update("""
                UPDATE feedback_upload_attempts SET state = 'PURGE_PENDING', lease_until = NULL, cleanup_after = ?
                WHERE state = 'WRITING' AND lease_until <= ? ORDER BY lease_until, id LIMIT 100
                """, cleanupAfter, now);
    }

    public void queueHiddenSubmission(final long feedbackId, final LocalDateTime now, final long graceSeconds) {
        jdbc.update(QUEUE_HIDDEN_ATTACHMENTS + " AND id = ?)", now, now, graceSeconds, feedbackId);
    }

    public void queueHiddenMemberAttachments(final long memberId, final LocalDateTime now, final long graceSeconds) {
        jdbc.update(QUEUE_HIDDEN_ATTACHMENTS + " AND member_id = ?)", now, now, graceSeconds, memberId);
    }

    public List<Long> dueCleanup(final LocalDateTime now) {
        return jdbc.queryForList("""
                SELECT id FROM feedback_upload_attempts WHERE state = 'PURGE_PENDING' AND cleanup_after <= ?
                ORDER BY cleanup_after, id LIMIT 30
                """, Long.class, now);
    }

    public List<String> objectKeys(final long attemptId) {
        return jdbc.queryForList("SELECT storage_key FROM feedback_attachments WHERE attempt_id = ?",
                String.class, attemptId);
    }

    public void finishCleanup(final long attemptId) {
        jdbc.update("DELETE FROM feedback_attachments WHERE attempt_id = ?", attemptId);
        jdbc.update("DELETE FROM feedback_upload_attempts WHERE id = ? AND state = 'PURGE_PENDING'", attemptId);
    }

    public void rescheduleCleanup(final long attemptId, final LocalDateTime next) {
        jdbc.update("""
                UPDATE feedback_upload_attempts SET cleanup_after = ?, cleanup_failures = cleanup_failures + 1
                WHERE id = ? AND state = 'PURGE_PENDING'
                """, next, attemptId);
    }
}
