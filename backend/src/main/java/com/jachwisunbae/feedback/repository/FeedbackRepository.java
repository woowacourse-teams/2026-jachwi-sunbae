package com.jachwisunbae.feedback.repository;

import com.jachwisunbae.feedback.domain.Feedback;
import com.jachwisunbae.feedback.domain.FeedbackSubmission;
import java.sql.Statement;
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

    private final JdbcTemplate jdbc;

    public FeedbackRepository(final JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<FeedbackSubmission> lockSubmission(final String submissionId) {
        return jdbc.query("""
                SELECT id, member_id, request_fingerprint, state, last_attempt_no, received_at, expires_at
                FROM feedback_submissions WHERE submission_id = ? FOR UPDATE
                """, (rs, row) -> new FeedbackSubmission(
                rs.getLong("id"), rs.getLong("member_id"), rs.getBytes("request_fingerprint"),
                FeedbackSubmission.State.valueOf(rs.getString("state")), rs.getInt("last_attempt_no"),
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
        Number id = key.getKey();
        if (id == null) {
            throw new IllegalStateException("의견 ID가 생성되지 않았습니다.");
        }
        return id.longValue();
    }

    public void markReceived(final long feedbackId, final Feedback feedback,
                             final LocalDateTime receivedAt, final LocalDateTime expiresAt) {
        jdbc.update("""
                UPDATE feedback_submissions SET state = 'RECEIVED', category = ?, content = ?, review_state = 'NEW',
                    received_at = ?, expires_at = ?, updated_at = ? WHERE id = ?
                """, feedback.type().name(), feedback.content(), receivedAt, expiresAt, receivedAt, feedbackId);
    }

    public List<Long> expiredSubmissions(final LocalDateTime now) {
        return jdbc.queryForList("""
                SELECT id FROM feedback_submissions WHERE state = 'RECEIVED' AND expires_at <= ?
                ORDER BY expires_at, id LIMIT 100
                """, Long.class, now);
    }

    public boolean hideExpired(final long id, final LocalDateTime now) {
        return jdbc.update(HIDE_SUBMISSIONS + """
                WHERE id = ? AND state = 'RECEIVED' AND expires_at <= ?
                """, now, id, now) == 1;
    }

    public void hideMemberSubmissions(final Long memberId, final LocalDateTime now) {
        jdbc.update(HIDE_SUBMISSIONS + " WHERE member_id = ? AND state IN ('PENDING', 'RECEIVED')", now, memberId);
    }

    public void moveReceivedSubmissions(final Long source, final Long target, final LocalDateTime now) {
        jdbc.update("""
                UPDATE feedback_submissions SET member_id = ?, updated_at = ?
                WHERE member_id = ? AND state = 'RECEIVED'
                """, target, now, source);
    }

    public void purgeEmptySubmissions(final LocalDateTime cutoff) {
        jdbc.update("""
                DELETE FROM feedback_submissions
                WHERE state IN ('PENDING', 'HIDDEN') AND updated_at < ?
                    AND NOT EXISTS (SELECT 1 FROM feedback_upload_attempts a WHERE a.feedback_id = feedback_submissions.id)
                LIMIT 100
                """, cutoff);
    }
}
