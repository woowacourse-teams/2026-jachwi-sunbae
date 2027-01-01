package com.jachwisunbae.feedback.service;

import com.jachwisunbae.feedback.domain.FeedbackUploadAttempt;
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
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class FeedbackCleanupService {

    private static final Logger LOG = LoggerFactory.getLogger(FeedbackCleanupService.class);

    private final FeedbackRepository submissions;
    private final FeedbackAttachmentRepository attachments;
    private final FeedbackQuotaRepository quotas;
    private final FeedbackStorage storage;
    private final TransactionTemplate transactions;
    private final Clock clock;

    public FeedbackCleanupService(final FeedbackRepository submissions, final FeedbackAttachmentRepository attachments,
                                  final FeedbackQuotaRepository quotas, final FeedbackStorage storage,
                                  final TransactionTemplate transactions, final Clock clock) {
        this.submissions = submissions;
        this.attachments = attachments;
        this.quotas = quotas;
        this.storage = storage;
        this.transactions = transactions;
        this.clock = clock;
    }

    public void processDue() {
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        attachments.expireAttempts(now, now.plus(FeedbackUploadAttempt.CLEANUP_GRACE));
        for (long id : submissions.expiredSubmissions(now)) {
            transactions.executeWithoutResult(status -> expire(id, now));
        }
        for (long attemptId : attachments.dueCleanup(now)) {
            deleteAttachments(attemptId);
        }
        submissions.purgeEmptySubmissions(now.minusDays(1));
        quotas.purgeBefore(FeedbackDailyQuota.dateAt(now).minusDays(1));
    }

    private void expire(final long feedbackId, final LocalDateTime now) {
        if (submissions.hideExpired(feedbackId, now)) {
            attachments.queueHiddenSubmission(feedbackId, now, FeedbackUploadAttempt.CLEANUP_GRACE.toSeconds());
        }
    }

    private void deleteAttachments(final long attemptId) {
        try {
            attachments.objectKeys(attemptId).forEach(storage::delete);
            transactions.executeWithoutResult(status -> attachments.finishCleanup(attemptId));
        } catch (RuntimeException exception) {
            LocalDateTime next = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).plusMinutes(5);
            attachments.rescheduleCleanup(attemptId, next);
            LOG.warn("의견 첨부 정리를 재예약했습니다.");
        }
    }
}
