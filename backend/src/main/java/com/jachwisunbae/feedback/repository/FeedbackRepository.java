package com.jachwisunbae.feedback.repository;

import com.jachwisunbae.feedback.domain.Feedback;
import com.jachwisunbae.feedback.domain.FeedbackAttachment;
import com.jachwisunbae.feedback.domain.FeedbackStatus;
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

    private static final String HIDE = """
            UPDATE feedback f LEFT JOIN feedback_attachment a ON a.feedback_id = f.id
            SET f.status = 'HIDDEN', f.request_fingerprint = NULL, f.category = NULL, f.content = NULL,
                f.expires_at = NULL, f.upload_until = NULL, f.updated_at = ?,
                a.cleanup_after = COALESCE(a.cleanup_after, ?)
            """;

    private final JdbcTemplate jdbc;

    public FeedbackRepository(final JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<FeedbackSubmission> findForUpdate(final String submissionId) {
        return jdbc.query("""
                SELECT id, member_id, request_fingerprint, status, upload_no, upload_until, received_at, expires_at
                FROM feedback WHERE submission_id = ? FOR UPDATE
                """, (rs, row) -> new FeedbackSubmission(
                rs.getLong("id"), rs.getLong("member_id"), rs.getBytes("request_fingerprint"),
                FeedbackStatus.valueOf(rs.getString("status")), rs.getInt("upload_no"),
                rs.getObject("upload_until", LocalDateTime.class), rs.getObject("received_at", LocalDateTime.class),
                rs.getObject("expires_at", LocalDateTime.class)), submissionId).stream().findFirst();
    }

    public int countReceived(final long memberId, final LocalDateTime from, final LocalDateTime until) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM feedback WHERE member_id = ? AND received_at >= ? AND received_at < ?
                """, Integer.class, memberId, from, until);
    }

    public long insert(final long memberId, final String submissionId, final byte[] fingerprint, final LocalDateTime now) {
        var key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO feedback (member_id, submission_id, request_fingerprint, status, created_at, updated_at)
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

    public void beginUpload(final long id, final int uploadNo, final LocalDateTime until, final LocalDateTime now) {
        jdbc.update("UPDATE feedback SET upload_no = ?, upload_until = ?, updated_at = ? WHERE id = ?",
                uploadNo, until, now, id);
    }

    public void cancelUpload(final long id, final int uploadNo, final LocalDateTime now) {
        jdbc.update("""
                UPDATE feedback f LEFT JOIN feedback_attachment a ON a.feedback_id = f.id AND a.upload_no = f.upload_no
                SET f.upload_until = NULL, a.cleanup_after = ?
                WHERE f.id = ? AND f.upload_no = ? AND f.status = 'PENDING'
                """, now.plus(FeedbackAttachment.CLEANUP_DELAY), id, uploadNo);
    }

    public boolean receive(final long id, final int uploadNo, final Feedback feedback,
                           final LocalDateTime now, final LocalDateTime expiresAt) {
        return jdbc.update("""
                UPDATE feedback SET status = 'NEW', category = ?, content = ?, received_at = ?, expires_at = ?,
                    upload_until = NULL, updated_at = ?
                WHERE id = ? AND status = 'PENDING' AND upload_no = ? AND (upload_no = 0 OR upload_until > ?)
                """, feedback.type().name(), feedback.content(), now, expiresAt, now, id, uploadNo, now) == 1;
    }

    public void moveReceived(final long source, final long target, final LocalDateTime now) {
        jdbc.update("""
                UPDATE feedback SET member_id = ?, updated_at = ?
                WHERE member_id = ? AND status IN ('NEW', 'IN_REVIEW', 'CLOSED') AND expires_at > ?
                """, target, now, source, now);
    }

    public void hideMember(final long memberId, final LocalDateTime now) {
        jdbc.update(HIDE + " WHERE f.member_id = ? AND f.status <> 'HIDDEN'",
                now, now.plus(FeedbackAttachment.CLEANUP_DELAY), memberId);
    }

    public void hideExpired(final LocalDateTime now) {
        List<Long> ids = jdbc.queryForList("""
                SELECT id FROM feedback WHERE expires_at <= ? ORDER BY expires_at, id LIMIT 100
                """, Long.class, now);
        for (long id : ids) {
            jdbc.update(HIDE + " WHERE f.id = ? AND f.expires_at <= ?", now, now.plus(FeedbackAttachment.CLEANUP_DELAY),
                    id, now);
        }
    }

    public void purgeEmpty(final LocalDateTime cutoff) {
        jdbc.update("""
                DELETE FROM feedback WHERE status IN ('PENDING', 'HIDDEN') AND updated_at < ?
                    AND NOT EXISTS (SELECT 1 FROM feedback_attachment WHERE feedback_id = feedback.id)
                LIMIT 100
                """, cutoff);
    }
}
