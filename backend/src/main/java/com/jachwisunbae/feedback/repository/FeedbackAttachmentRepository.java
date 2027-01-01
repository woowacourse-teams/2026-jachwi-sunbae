package com.jachwisunbae.feedback.repository;

import com.jachwisunbae.feedback.domain.FeedbackAttachment;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class FeedbackAttachmentRepository {

    private final JdbcTemplate jdbc;

    public FeedbackAttachmentRepository(final JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean insert(final long feedbackId, final int uploadNo, final int position,
                          final FeedbackAttachment file, final LocalDateTime now) {
        return jdbc.update("""
                INSERT INTO feedback_attachment
                    (feedback_id, upload_no, position, media_type, byte_size, storage_key, cleanup_after)
                SELECT id, upload_no, ?, ?, ?, ?, DATE_ADD(upload_until, INTERVAL ? SECOND)
                FROM feedback WHERE id = ? AND status = 'PENDING' AND upload_no = ? AND upload_until > ?
                """, position, file.mediaType(), file.size(), file.key(), FeedbackAttachment.CLEANUP_DELAY.toSeconds(),
                feedbackId, uploadNo, now) == 1;
    }

    public void keep(final long feedbackId, final int uploadNo) {
        jdbc.update("UPDATE feedback_attachment SET cleanup_after = NULL WHERE feedback_id = ? AND upload_no = ?",
                feedbackId, uploadNo);
    }

    public List<String> dueKeys(final LocalDateTime now) {
        return jdbc.queryForList("""
                SELECT storage_key FROM feedback_attachment WHERE cleanup_after <= ?
                ORDER BY cleanup_after, id LIMIT 90
                """, String.class, now);
    }

    public void delete(final String key) {
        jdbc.update("DELETE FROM feedback_attachment WHERE storage_key = ? AND cleanup_after IS NOT NULL", key);
    }

    public void retryDeletion(final String key, final LocalDateTime next) {
        jdbc.update("""
                UPDATE feedback_attachment SET cleanup_after = ?, cleanup_failures = cleanup_failures + 1
                WHERE storage_key = ? AND cleanup_after IS NOT NULL
                """, next, key);
    }
}
