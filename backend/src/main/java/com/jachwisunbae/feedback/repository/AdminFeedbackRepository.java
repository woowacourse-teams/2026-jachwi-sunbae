package com.jachwisunbae.feedback.repository;

import com.jachwisunbae.feedback.domain.FeedbackStatus;
import com.jachwisunbae.feedback.domain.FeedbackType;
import com.jachwisunbae.feedback.repository.FeedbackRepository.Entry;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AdminFeedbackRepository {

    private static final String COLUMNS = "id, category, content, status, created_at, updated_at";
    private static final String DETAILS = "SELECT " + COLUMNS + ", admin_note, review_version FROM feedback ";
    private final JdbcTemplate jdbc;

    public AdminFeedbackRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Page search(Search search, int size) {
        StringBuilder where = new StringBuilder(" WHERE created_at > ?");
        List<Object> args = new ArrayList<>();
        args.add(search.cutoff());
        if (search.type() != null) {
            where.append(" AND category = ?");
            args.add(search.type().name());
        }
        if (search.pending()) {
            where.append(" AND status IN ('NEW', 'IN_REVIEW')");
        } else if (search.status() != null) {
            where.append(" AND status = ?");
            args.add(search.status().name());
        }
        if (search.start() != null) {
            where.append(" AND created_at >= ?");
            args.add(search.start());
        }
        if (search.end() != null) {
            where.append(" AND created_at < ?");
            args.add(search.end());
        }
        if (!search.query().isEmpty()) {
            where.append(" AND LOCATE(?, content) > 0");
            args.add(search.query());
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM feedback" + where, Long.class, args.toArray());
        List<Entry> entries = List.of();
        long offset = (long) search.page() * size;
        if (total != null && total > offset) {
            args.add(size);
            args.add(offset);
            entries = jdbc.query("SELECT " + COLUMNS + " FROM feedback" + where
                    + " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?", FeedbackRepository.MAPPER, args.toArray());
        }
        return new Page(entries, total == null ? 0 : total);
    }

    public Optional<Reviewable> find(UUID id, LocalDateTime cutoff, boolean lock) {
        return jdbc.query(DETAILS + "WHERE id = ? AND created_at > ?" + (lock ? " FOR UPDATE" : ""),
                (rs, row) -> new Reviewable(FeedbackRepository.MAPPER.mapRow(rs, row),
                        rs.getString("admin_note"), rs.getLong("review_version")), id.toString(), cutoff)
                .stream().findFirst();
    }

    public List<Review> reviews(UUID id, int limit) {
        return jdbc.query("""
                SELECT admin_id, previous_status, next_status, note_changed, changed_at
                FROM feedback_reviews WHERE feedback_id = ? ORDER BY id DESC LIMIT ?
                """, (rs, row) -> new Review(rs.getString(1), FeedbackStatus.valueOf(rs.getString(2)),
                FeedbackStatus.valueOf(rs.getString(3)), rs.getBoolean(4), rs.getObject(5, LocalDateTime.class)),
                id.toString(), limit);
    }

    public void update(Reviewable before, FeedbackStatus status, String note, Review review) {
        String id = before.entry().id().toString();
        jdbc.update("""
                UPDATE feedback SET status = ?, admin_note = ?, review_version = review_version + 1, updated_at = ?
                WHERE id = ?
                """, status.name(), note, before.entry().status() == status ? before.entry().updatedAt() : review.changedAt(), id);
        jdbc.update("""
                INSERT INTO feedback_reviews (feedback_id, admin_id, previous_status, next_status, note_changed, changed_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, id, review.adminId(), review.previousStatus().name(), review.nextStatus().name(),
                review.noteChanged(), review.changedAt());
    }

    public record Search(FeedbackType type, FeedbackStatus status, boolean pending, LocalDateTime start,
                         LocalDateTime end, LocalDateTime cutoff, String query, int page) {
    }

    public record Page(List<Entry> items, long total) {
    }

    public record Reviewable(Entry entry, String note, long version) {
    }

    public record Review(String adminId, FeedbackStatus previousStatus, FeedbackStatus nextStatus,
                         boolean noteChanged, LocalDateTime changedAt) {
    }
}
