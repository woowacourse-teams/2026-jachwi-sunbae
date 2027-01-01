package com.jachwisunbae.feedback.service;

import com.jachwisunbae.feedback.repository.FeedbackAttachmentRepository;
import com.jachwisunbae.feedback.repository.FeedbackQuotaRepository;
import com.jachwisunbae.feedback.repository.FeedbackRepository;
import com.jachwisunbae.feedback.storage.FeedbackStorage;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class FeedbackCleanupService {

    private static final Logger LOG = LoggerFactory.getLogger(FeedbackCleanupService.class);

    private final FeedbackRepository submissions;
    private final FeedbackAttachmentRepository attachments;
    private final FeedbackQuotaRepository quotas;
    private final FeedbackStorage storage;
    private final FeedbackLifecycle lifecycle;
    private final Clock clock;

    public FeedbackCleanupService(final FeedbackRepository submissions, final FeedbackAttachmentRepository attachments,
                                  final FeedbackQuotaRepository quotas, final FeedbackStorage storage,
                                  final FeedbackLifecycle lifecycle, final Clock clock) {
        this.submissions = submissions;
        this.attachments = attachments;
        this.quotas = quotas;
        this.storage = storage;
        this.lifecycle = lifecycle;
        this.clock = clock;
    }

    public void processDue() {
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        attachments.expireAttempts(now, now.plus(FeedbackLifecycle.CLEANUP_GRACE));
        for (long id : submissions.expiredSubmissions(now)) {
            lifecycle.expire(id, now);
        }
        for (long attemptId : attachments.dueCleanup(now)) {
            deleteAttachments(attemptId);
        }
        submissions.purgeEmptySubmissions(now.minusDays(1));
        quotas.purgeBefore(FeedbackLifecycle.quotaDate(now).minusDays(1));
    }

    private void deleteAttachments(final long attemptId) {
        try {
            attachments.objectKeys(attemptId).forEach(storage::delete);
            lifecycle.finishCleanup(attemptId);
        } catch (RuntimeException exception) {
            LocalDateTime next = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).plusMinutes(5);
            attachments.rescheduleCleanup(attemptId, next);
            LOG.warn("의견 첨부 정리를 재예약했습니다.");
        }
    }
}
