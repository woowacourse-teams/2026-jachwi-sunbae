package com.jachwisunbae.admin.repository;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AdminDashboardRepository {

    private final JdbcTemplate jdbc;

    public AdminDashboardRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<DailyCreations> creations(LocalDateTime from, LocalDateTime to) {
        return jdbc.query("""
                SELECT day, SUM(accounts) AS accounts, SUM(records) AS records
                FROM (
                    SELECT DATE(DATE_ADD(created_at, INTERVAL 9 HOUR)) AS day, COUNT(*) AS accounts, 0 AS records
                    FROM members WHERE created_at >= ? AND created_at < ? GROUP BY day
                    UNION ALL
                    SELECT DATE(DATE_ADD(created_at, INTERVAL 9 HOUR)) AS day, 0 AS accounts, COUNT(*) AS records
                    FROM properties WHERE created_at >= ? AND created_at < ? GROUP BY day
                ) dates GROUP BY day ORDER BY day
                """, (rs, row) -> new DailyCreations(rs.getObject(1, LocalDate.class), rs.getLong(2), rs.getLong(3)),
                from, to, from, to);
    }

    public long receivedFeedback(LocalDateTime from, LocalDateTime to, LocalDateTime cutoff) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM feedback WHERE created_at >= ? AND created_at < ? AND created_at > ?
                """, Long.class, from, to, cutoff);
    }

    public long pendingFeedback(LocalDateTime cutoff) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM feedback WHERE created_at > ? AND status IN ('NEW', 'IN_REVIEW')
                """, Long.class, cutoff);
    }

    public List<PendingFeedback> recentPendingFeedback(LocalDateTime cutoff) {
        return jdbc.query("""
                SELECT id, category, status, LEFT(content, 100), created_at
                FROM feedback WHERE created_at > ? AND status IN ('NEW', 'IN_REVIEW')
                ORDER BY created_at DESC, id DESC LIMIT 5
                """, (rs, row) -> new PendingFeedback(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getObject(5, LocalDateTime.class).toInstant(ZoneOffset.UTC)), cutoff);
    }

    public record DailyCreations(LocalDate day, long newAccounts, long newRecords) {
    }

    public record PendingFeedback(String id, String type, String status, String preview, Instant createdAt) {
    }
}
