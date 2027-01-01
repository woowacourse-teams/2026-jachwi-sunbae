package com.jachwisunbae.feedback.service;

import com.jachwisunbae.feedback.repository.FeedbackAttachmentRepository;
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
    private final FeedbackStorage storage;
    private final Clock clock;

    public FeedbackCleanupService(final FeedbackRepository submissions, final FeedbackAttachmentRepository attachments,
                                  final FeedbackStorage storage, final Clock clock) {
        this.submissions = submissions;
        this.attachments = attachments;
        this.storage = storage;
        this.clock = clock;
    }

    public void processDue() {
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        submissions.hideExpired(now);
        for (String key : attachments.dueKeys(now)) {
            deleteAttachment(key);
        }
        submissions.purgeEmpty(now.minusDays(1));
    }

    private void deleteAttachment(final String key) {
        try {
            storage.delete(key);
            attachments.delete(key);
        } catch (RuntimeException exception) {
            attachments.retryDeletion(key, LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).plusMinutes(5));
            LOG.warn("의견 첨부 정리를 재예약했습니다.");
        }
    }
}
