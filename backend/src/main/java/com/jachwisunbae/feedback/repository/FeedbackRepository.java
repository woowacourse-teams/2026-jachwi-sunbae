package com.jachwisunbae.feedback.repository;

import com.jachwisunbae.feedback.domain.FeedbackAttachment;
import com.jachwisunbae.feedback.domain.FeedbackSubmission;
import com.jachwisunbae.feedback.domain.FeedbackUploadAttempt;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class FeedbackRepository {

    private static final String HIDE_SUBMISSIONS = """
            UPDATE feedback_submissions SET state = 'HIDDEN', request_fingerprint = NULL,
                category = NULL, content = NULL, review_state = NULL, expires_at = NULL, updated_at = ?
            """;

    private static final String QUEUE_HIDDEN_ATTACHMENTS = """
            UPDATE feedback_upload_attempts
            SET cleanup_after = DATE_ADD(GREATEST(COALESCE(lease_until, ?), ?), INTERVAL ? SECOND),
                state = 'PURGE_PENDING', lease_until = NULL
            WHERE state IN ('WRITING', 'COMMITTED')
                AND feedback_id IN (SELECT id FROM feedback_submissions WHERE state = 'HIDDEN'
            """;

    private final JdbcTemplate jdbc;

    public FeedbackRepository(final JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<FeedbackSubmission> lockSubmission(final String submissionId) {
        return jdbc.query("""
                SELECT id, member_id, request_fingerprint, state, last_attempt_no, received_at, expires_at
                FROM feedback_submissions WHERE submission_id = ? FOR UPDATE
                """, (rs, row) -> new FeedbackSubmission(rs.getLong("id"), rs.getLong("member_id"),
                rs.getBytes("request_fingerprint"), FeedbackSubmission.State.valueOf(rs.getString("state")), rs.getInt("last_attempt_no"),
                rs.getObject("received_at", LocalDateTime.class), rs.getObject("expires_at", LocalDateTime.class)),
                submissionId).stream().findFirst();
    }

    public long insertPendingSubmission(final long memberId, final String submissionId, final byte[] fingerprint,
                                        final LocalDateTime now) {
        var key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO feedback_submissions
                        (member_id, submission_id, request_fingerprint, state, created_at, updated_at)
                    VALUES (?, ?, ?, 'PENDING', ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, memberId);
            statement.setString(2, submissionId);
            statement.setBytes(3, fingerprint);
            statement.setObject(4, now);
            statement.setObject(5, now);
            return statement;
        }, key);
        return key.getKey().longValue();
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
        return new FeedbackUploadAttempt(key.getKey().longValue(), number, leaseUntil);
    }

    public int receivedCount(final long memberId, final LocalDate date) {
        return jdbc.query("""
                SELECT received_count FROM feedback_daily_quotas WHERE member_id = ? AND quota_date = ?
                """, (rs, row) -> rs.getInt(1), memberId, date).stream().findFirst().orElse(0);
    }

    public void addReceipt(final long memberId, final LocalDate date) {
        jdbc.update("""
                INSERT INTO feedback_daily_quotas (member_id, quota_date, received_count) VALUES (?, ?, 1)
                ON DUPLICATE KEY UPDATE received_count = received_count + 1
                """, memberId, date);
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

    public void markReceived(final long feedbackId, final String category, final String content,
                             final LocalDateTime receivedAt, final LocalDateTime expiresAt) {
        jdbc.update("""
                UPDATE feedback_submissions SET state = 'RECEIVED', category = ?, content = ?, review_state = 'NEW',
                    received_at = ?, expires_at = ?, updated_at = ? WHERE id = ?
                """, category, content, receivedAt, expiresAt, receivedAt, feedbackId);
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

    public List<Long> expiredSubmissions(final LocalDateTime now) {
        return jdbc.queryForList("""
                SELECT id FROM feedback_submissions WHERE state = 'RECEIVED' AND expires_at <= ?
                ORDER BY expires_at, id LIMIT 100
                """, Long.class, now);
    }

    public void hideExpired(final long id, final LocalDateTime now, final long graceSeconds) {
        int hidden = jdbc.update(HIDE_SUBMISSIONS + """
                WHERE id = ? AND state = 'RECEIVED' AND expires_at <= ?
                """, now, id, now);
        if (hidden == 1) {
            jdbc.update(QUEUE_HIDDEN_ATTACHMENTS + " AND id = ?)", now, now, graceSeconds, id);
        }
    }

    public void hideMemberSubmissions(final Long memberId, final LocalDateTime now, final long graceSeconds) {
        jdbc.update(HIDE_SUBMISSIONS + " WHERE member_id = ? AND state IN ('PENDING', 'RECEIVED')", now, memberId);
        jdbc.update(QUEUE_HIDDEN_ATTACHMENTS + " AND member_id = ?)", now, now, graceSeconds, memberId);
    }

    public void moveReceivedSubmissions(final Long source, final Long target, final LocalDateTime now) {
        jdbc.update("""
                UPDATE feedback_submissions SET member_id = ?, updated_at = ?
                WHERE member_id = ? AND state = 'RECEIVED'
                """, target, now, source);
    }

    public void mergeQuota(final Long source, final Long target, final LocalDate date) {
        jdbc.update("""
                INSERT INTO feedback_daily_quotas (member_id, quota_date, received_count)
                SELECT ?, quota_date, received_count FROM feedback_daily_quotas source
                WHERE source.member_id = ? AND source.quota_date = ?
                ON DUPLICATE KEY UPDATE received_count = LEAST(5, feedback_daily_quotas.received_count + source.received_count)
                """, target, source, date);
        jdbc.update("DELETE FROM feedback_daily_quotas WHERE member_id = ?", source);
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

    public void purgeEmptySubmissions(final LocalDateTime cutoff, final LocalDate quotaCutoff) {
        jdbc.update("""
                DELETE FROM feedback_submissions
                WHERE state IN ('PENDING', 'HIDDEN') AND updated_at < ?
                    AND NOT EXISTS (SELECT 1 FROM feedback_upload_attempts a WHERE a.feedback_id = feedback_submissions.id)
                LIMIT 100
                """, cutoff);
        jdbc.update("DELETE FROM feedback_daily_quotas WHERE quota_date < ? LIMIT 100", quotaCutoff);
    }
}
