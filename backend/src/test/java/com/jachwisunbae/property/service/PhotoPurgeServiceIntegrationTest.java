package com.jachwisunbae.property.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.willDoNothing;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.jachwisunbae.property.storage.PhotoStorage;
import com.jachwisunbae.support.IntegrationTest;
import com.jachwisunbae.support.TestClock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

// 사진 파일은 S3에 있으므로 저장소만 대역으로 두고, 보관 기간 판단은 실제 MySQL로 검증한다.
@Transactional
class PhotoPurgeServiceIntegrationTest extends IntegrationTest {

    private static final long MEMBER_ID = 1L;
    private static final long PROPERTY_ID = 10L;
    private static final LocalDateTime DELETED_AT = LocalDateTime.of(2026, 1, 1, 0, 0);
    private static final LocalDateTime DEADLINE = DELETED_AT.plusDays(90);

    @Autowired
    private PhotoPurgeService service;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private PhotoStorage photoStorage;
    @Autowired
    private TestClock clock;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("INSERT INTO members (id, created_at, updated_at) VALUES (?, NOW(6), NOW(6))", MEMBER_ID);
        jdbcTemplate.update("INSERT INTO properties (id, member_id, name, created_at) VALUES (?, ?, '판교 원룸', NOW(6))",
                PROPERTY_ID, MEMBER_ID);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("매물·회원을 지운 뒤 90일 직전까지는 파일을 보존하고, 90일이 되면 원본·썸네일을 파기한다")
    void purgesFilesOnlyAfterRetention(boolean memberDeletion) {
        // given
        long photoId = insertPhoto("photos/a.png", "photos/thumbnails/a.jpg");
        if (memberDeletion) {
            jdbcTemplate.update("UPDATE members SET deleted_at = ? WHERE id = ?", DELETED_AT, MEMBER_ID);
        } else {
            jdbcTemplate.update("UPDATE properties SET deleted_at = ? WHERE id = ?", DELETED_AT, PROPERTY_ID);
        }
        clockAt(DEADLINE.minusNanos(1_000));
        assertThat(service.purgeExpired()).isZero();
        verifyNoInteractions(photoStorage);

        // when
        clockAt(DEADLINE);
        int purged = service.purgeExpired();

        // then
        assertThat(purged).isOne();
        verify(photoStorage).delete("photos/a.png");
        verify(photoStorage).delete("photos/thumbnails/a.jpg");
        assertThat(purgedAt(photoId)).isEqualTo(DEADLINE);
        assertThat(service.purgeExpired()).isZero();
    }

    @Test
    @DisplayName("매물이 남아 있으면 개별 삭제한 사진 파일은 기간이 지나도 파기하지 않는다")
    void keepsIndividuallyDeletedPhotoOfActiveProperty() {
        // given
        long photoId = insertPhoto("photos/a.png", null);
        jdbcTemplate.update("UPDATE property_photos SET deleted_at = ? WHERE id = ?", DELETED_AT, photoId);
        clockAt(DELETED_AT.plusDays(120));

        // when
        int purged = service.purgeExpired();

        // then
        assertThat(purged).isZero();
        verifyNoInteractions(photoStorage);
        assertThat(purgedAt(photoId)).isNull();
    }

    @Test
    @DisplayName("파일 삭제에 실패하면 5분 뒤 다시 시도하고, 그동안 다른 사진의 파기는 계속한다")
    void retriesFailedPurgeLater() {
        // given
        long failing = insertPhoto("photos/fail.png", null);
        long other = insertPhoto("photos/ok.png", null);
        jdbcTemplate.update("UPDATE properties SET deleted_at = ? WHERE id = ?", DELETED_AT, PROPERTY_ID);
        willThrow(new IllegalStateException("injected storage failure")).given(photoStorage).delete("photos/fail.png");
        clockAt(DEADLINE);

        // when
        int purged = service.purgeExpired();

        // then
        assertThat(purged).isOne();
        assertThat(purgedAt(failing)).isNull();
        assertThat(purgedAt(other)).isEqualTo(DEADLINE);
        willDoNothing().given(photoStorage).delete("photos/fail.png");
        clockAt(DEADLINE.plusMinutes(5).minusNanos(1_000));
        assertThat(service.purgeExpired()).isZero();
        clockAt(DEADLINE.plusMinutes(5));
        assertThat(service.purgeExpired()).isOne();
        assertThat(purgedAt(failing)).isEqualTo(DEADLINE.plusMinutes(5));
    }

    private long insertPhoto(String storageKey, String thumbnailKey) {
        jdbcTemplate.update("""
                INSERT INTO property_photos
                    (property_id, member_id, storage_key, thumbnail_storage_key, content_type, size_bytes, created_at)
                VALUES (?, ?, ?, ?, 'image/png', 68, NOW(6))
                """, PROPERTY_ID, MEMBER_ID, storageKey, thumbnailKey);
        return jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private LocalDateTime purgedAt(long photoId) {
        return jdbcTemplate.queryForObject("SELECT storage_purged_at FROM property_photos WHERE id = ?",
                LocalDateTime.class, photoId);
    }

    private void clockAt(LocalDateTime time) {
        clock.set(time.toInstant(ZoneOffset.UTC));
    }
}
