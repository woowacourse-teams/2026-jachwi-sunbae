package com.jachwisunbae.property.scheduler;

import com.jachwisunbae.property.service.PhotoPurgeService;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// 보관 기간 90일이 지난 사진 파일을 1분마다 파기한다.
@Slf4j
@Component
@ConditionalOnProperty(name = "photo.purge.enabled", havingValue = "true")
public class PhotoPurgeScheduler {

    private final PhotoPurgeService service;

    public PhotoPurgeScheduler(PhotoPurgeService service) {
        this.service = service;
    }

    @Scheduled(initialDelay = 1, fixedDelay = 1, timeUnit = TimeUnit.MINUTES)
    public void purge() {
        try {
            service.purgeExpired();
        } catch (RuntimeException exception) {
            // DB 장애 등으로 이번 회차가 실패해도 다음 회차에 다시 처리한다.
            log.warn("Photo purge batch failed: type={}", exception.getClass().getSimpleName(), exception);
        }
    }
}
