package com.jachwisunbae.feedback.repository;

import com.jachwisunbae.feedback.domain.Feedback;
import com.jachwisunbae.feedback.domain.FeedbackStatus;
import com.jachwisunbae.feedback.domain.FeedbackType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class FeedbackRepository {

    private static final String SELECT = "SELECT id, category, content, status, created_at, updated_at FROM feedback ";
    private static final String PAGE = " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?";
    private static final RowMapper<Entry> MAPPER = (rs, row) -> new Entry(UUID.fromString(rs.getString("id")),
            FeedbackType.valueOf(rs.getString("category")), rs.getString("content"),
            FeedbackStatus.valueOf(rs.getString("status")), rs.getObject("created_at", LocalDateTime.class),
            rs.getObject("updated_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;

    public FeedbackRepository(final JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(final UUID id, final long memberId, final Feedback feedback, final LocalDateTime now) {
        jdbc.update("""
                INSERT INTO feedback (id, member_id, category, content, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, id.toString(), memberId, feedback.type().name(), feedback.content(), now, now);
    }

    public Optional<Entry> findById(final UUID id, final LocalDateTime cutoff) {
        return jdbc.query(SELECT + "WHERE id = ? AND created_at > ?", MAPPER,
                id.toString(), cutoff).stream().findFirst();
    }

    public Optional<Entry> findOwned(final UUID id, final long memberId, final LocalDateTime cutoff) {
        return jdbc.query(SELECT + "WHERE id = ? AND member_id = ? AND created_at > ?", MAPPER,
                id.toString(), memberId, cutoff).stream().findFirst();
    }

    public List<Entry> findByMember(final long memberId, final LocalDateTime cutoff, final int limit, final long offset) {
        return jdbc.query(SELECT + "WHERE member_id = ? AND created_at > ?" + PAGE,
                MAPPER, memberId, cutoff, limit, offset);
    }

    public List<Entry> findAll(final LocalDateTime cutoff, final int limit, final long offset) {
        return jdbc.query(SELECT + "WHERE created_at > ?" + PAGE, MAPPER, cutoff, limit, offset);
    }

    public boolean updateStatus(final UUID id, final FeedbackStatus status, final LocalDateTime now,
                                final LocalDateTime cutoff) {
        // 기존 상태와 먼저 비교해 동일한 상태를 재저장해도 처리 시각을 유지한다.
        return jdbc.update("""
                UPDATE feedback
                SET updated_at = CASE WHEN status = ? THEN updated_at ELSE ? END, status = ?
                WHERE id = ? AND created_at > ?
                """, status.name(), now, status.name(), id.toString(), cutoff) > 0;
    }

    public void deleteExpired(final LocalDateTime cutoff) {
        jdbc.update("DELETE FROM feedback WHERE created_at <= ? LIMIT 1000", cutoff);
    }

    public record Entry(UUID id, FeedbackType type, String content, FeedbackStatus status,
                        LocalDateTime createdAt, LocalDateTime updatedAt) {
    }
}
