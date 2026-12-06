package com.jachwisunbae.property.repository;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PhotoPurgeRepository {

    private final JdbcTemplate jdbc;

    public PhotoPurgeRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // 매물이나 회원의 삭제 시각이 기준 시각 이전이고 아직 파기하지 않은 사진을 고른다.
    // 개별 삭제한 사진도 부모가 삭제되면 함께 파기한다.
    public List<ExpiredPhoto> findExpired(LocalDateTime deletedBefore, LocalDateTime now, int limit) {
        return jdbc.query("""
                SELECT ph.id, ph.storage_key, ph.thumbnail_storage_key
                FROM property_photos ph
                JOIN properties p ON p.id = ph.property_id
                JOIN members m ON m.id = p.member_id
                WHERE ph.storage_purged_at IS NULL
                  AND (p.deleted_at <= ? OR m.deleted_at <= ?)
                  AND (ph.storage_purge_next_attempt_at IS NULL OR ph.storage_purge_next_attempt_at <= ?)
                ORDER BY ph.id
                LIMIT ?
                """, (rs, row) -> new ExpiredPhoto(rs.getLong("id"), rs.getString("storage_key"),
                rs.getString("thumbnail_storage_key")), deletedBefore, deletedBefore, now, limit);
    }

    public void markPurged(long photoId, LocalDateTime purgedAt) {
        jdbc.update("""
                UPDATE property_photos SET storage_purged_at = ?, storage_purge_next_attempt_at = NULL WHERE id = ?
                """, purgedAt, photoId);
    }

    public void retryLater(long photoId, LocalDateTime nextAttemptAt) {
        jdbc.update("UPDATE property_photos SET storage_purge_next_attempt_at = ? WHERE id = ?", nextAttemptAt, photoId);
    }

    public record ExpiredPhoto(long id, String storageKey, String thumbnailKey) {
    }
}
