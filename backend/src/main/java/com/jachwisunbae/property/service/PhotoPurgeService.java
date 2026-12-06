package com.jachwisunbae.property.service;

import com.jachwisunbae.property.repository.PhotoPurgeRepository;
import com.jachwisunbae.property.repository.PhotoPurgeRepository.ExpiredPhoto;
import com.jachwisunbae.property.storage.PhotoStorage;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

// POL-AUTH-016: 삭제한 매물과 탈퇴한 회원의 사진 파일은 삭제한 날부터 90일 보관한 뒤 파기한다.
// 사진 메타데이터는 남기고 파기한 시각만 기록한다. 파일 삭제가 실패하면 5분 뒤, DB 기록이 실패하면 다음 실행 때 다시 시도한다.
@Slf4j
@Service
public class PhotoPurgeService {

    static final Duration RETENTION = Duration.ofDays(90);
    private static final Duration RETRY_DELAY = Duration.ofMinutes(5);
    private static final int BATCH_SIZE = 20;

    private final PhotoPurgeRepository photos;
    private final PhotoStorage storage;
    private final Clock clock;

    public PhotoPurgeService(PhotoPurgeRepository photos, PhotoStorage storage, Clock clock) {
        this.photos = photos;
        this.storage = storage;
        this.clock = clock;
    }

    // 파기를 마친 사진 수를 반환한다.
    public int purgeExpired() {
        LocalDateTime now = LocalDateTime.now(clock);
        int purged = 0;
        for (ExpiredPhoto photo : photos.findExpired(now.minus(RETENTION), now, BATCH_SIZE)) {
            try {
                storage.delete(photo.storageKey());
                if (photo.thumbnailKey() != null) {
                    storage.delete(photo.thumbnailKey());
                }
                photos.markPurged(photo.id(), now);
                purged++;
            } catch (RuntimeException exception) {
                photos.retryLater(photo.id(), now.plus(RETRY_DELAY));
                log.warn("Photo file purge failed: photoId={}, type={}", photo.id(),
                        exception.getClass().getSimpleName(), exception);
            }
        }
        return purged;
    }
}
