package com.jachwisunbae.feedback.service;

import com.jachwisunbae.feedback.repository.FeedbackRepository;
import com.jachwisunbae.feedback.storage.FeedbackStorage;
import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class FeedbackCleanup {

    private static final Logger LOG = LoggerFactory.getLogger(FeedbackCleanup.class);

    private final AtomicBoolean running = new AtomicBoolean();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("feedback-cleanup").factory());

    private final FeedbackRepository repository;
    private final FeedbackStorage storage;
    private final FeedbackLifecycle lifecycle;
    private final TransactionTemplate transactions;
    private final Clock clock;

    FeedbackCleanup(final FeedbackRepository repository, final FeedbackStorage storage, final FeedbackLifecycle lifecycle,
                    final TransactionTemplate transactions, final Clock clock) {
        this.repository = repository;
        this.storage = storage;
        this.lifecycle = lifecycle;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT1M")
    void clean() {
        if (worker.isShutdown() || !running.compareAndSet(false, true)) {
            return;
        }
        // 지연된 S3 삭제가 다른 도메인의 예약 작업 실행을 막지 않게 한다.
        worker.execute(() -> {
            try {
                cleanAt(LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
            } catch (RuntimeException exception) {
                LOG.warn("의견 정리 작업이 실패했습니다. 다음 주기에 재시도합니다.");
            } finally {
                running.set(false);
            }
        });
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }

    private void cleanAt(final LocalDateTime now) {
        LocalDateTime afterGrace = now.plus(FeedbackLifecycle.CLEANUP_GRACE);
        repository.expireAttempts(now, afterGrace);
        for (long id : repository.expiredSubmissions(now)) {
            transactions.executeWithoutResult(status -> lifecycle.expire(id, now));
        }
        for (long id : repository.dueCleanup(now)) {
            try {
                repository.objectKeys(id).forEach(storage::delete);
                transactions.executeWithoutResult(status -> repository.finishCleanup(id));
            } catch (RuntimeException exception) {
                repository.rescheduleCleanup(id, LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).plusMinutes(5));
                LOG.warn("의견 첨부 정리를 재예약했습니다.");
            }
        }
        repository.purgeEmptySubmissions(now.minusDays(1),
                FeedbackLifecycle.quotaDate(now).minusDays(1));
    }
}
