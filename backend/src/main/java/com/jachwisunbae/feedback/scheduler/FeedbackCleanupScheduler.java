package com.jachwisunbae.feedback.scheduler;

import com.jachwisunbae.feedback.service.FeedbackCleanupService;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class FeedbackCleanupScheduler {

    private static final Logger LOG = LoggerFactory.getLogger(FeedbackCleanupScheduler.class);

    private final AtomicBoolean running = new AtomicBoolean();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("feedback-cleanup").factory());

    private final FeedbackCleanupService service;

    public FeedbackCleanupScheduler(final FeedbackCleanupService service) {
        this.service = service;
    }

    @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT1M")
    public void clean() {
        if (worker.isShutdown() || !running.compareAndSet(false, true)) {
            return;
        }
        // 지연된 S3 삭제가 다른 도메인의 예약 작업 실행을 막지 않게 한다.
        worker.execute(() -> {
            try {
                service.processDue();
            } catch (RuntimeException exception) {
                LOG.warn("의견 정리 작업이 실패했습니다. 다음 주기에 재시도합니다.");
            } finally {
                running.set(false);
            }
        });
    }

    @PreDestroy
    public void stop() {
        worker.shutdownNow();
    }
}
