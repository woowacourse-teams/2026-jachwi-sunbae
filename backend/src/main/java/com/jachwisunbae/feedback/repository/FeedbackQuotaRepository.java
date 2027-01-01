package com.jachwisunbae.feedback.repository;

import java.time.LocalDate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class FeedbackQuotaRepository {

    private final JdbcTemplate jdbc;

    public FeedbackQuotaRepository(final JdbcTemplate jdbc) {
        this.jdbc = jdbc;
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

    public void mergeQuota(final Long source, final Long target, final LocalDate date, final int dailyLimit) {
        jdbc.update("""
                INSERT INTO feedback_daily_quotas (member_id, quota_date, received_count)
                SELECT ?, quota_date, received_count FROM feedback_daily_quotas source
                WHERE source.member_id = ? AND source.quota_date = ?
                ON DUPLICATE KEY UPDATE received_count = LEAST(?, feedback_daily_quotas.received_count + source.received_count)
                """, target, source, date, dailyLimit);
        jdbc.update("DELETE FROM feedback_daily_quotas WHERE member_id = ?", source);
    }

    public void purgeBefore(final LocalDate cutoff) {
        jdbc.update("DELETE FROM feedback_daily_quotas WHERE quota_date < ? LIMIT 100", cutoff);
    }
}
