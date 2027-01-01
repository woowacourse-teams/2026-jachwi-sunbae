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

    private static final String SELECT = "SELECT id, category, content, status, created_at FROM feedback ";
    private static final String PAGE = " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?";
    private static final RowMapper<Entry> MAPPER = (rs, row) -> new Entry(UUID.fromString(rs.getString("id")),
            FeedbackType.valueOf(rs.getString("category")), rs.getString("content"),
            FeedbackStatus.valueOf(rs.getString("status")), rs.getObject("created_at", LocalDateTime.class));

    private final JdbcTemplate jdbc;

    public FeedbackRepository(final JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(final UUID id, final long memberId, final Feedback feedback, final LocalDateTime now) {
        jdbc.update("INSERT INTO feedback (id, member_id, category, content, created_at) VALUES (?, ?, ?, ?, ?)",
                id.toString(), memberId, feedback.type().name(), feedback.content(), now);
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

    public boolean updateStatus(final UUID id, final FeedbackStatus status, final LocalDateTime cutoff) {
        return jdbc.update("UPDATE feedback SET status = ? WHERE id = ? AND created_at > ?",
                status.name(), id.toString(), cutoff) > 0;
    }

    public void deleteExpired(final LocalDateTime cutoff) {
        jdbc.update("DELETE FROM feedback WHERE created_at <= ? LIMIT 1000", cutoff);
    }

    public record Entry(UUID id, FeedbackType type, String content, FeedbackStatus status, LocalDateTime createdAt) {
    }
}
