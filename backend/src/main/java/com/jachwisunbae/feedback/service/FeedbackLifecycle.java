package com.jachwisunbae.feedback.service;

import com.jachwisunbae.feedback.repository.FeedbackAttachmentRepository;
import com.jachwisunbae.feedback.repository.FeedbackQuotaRepository;
import com.jachwisunbae.feedback.repository.FeedbackRepository;
import com.jachwisunbae.member.repository.MemberDataLifecycle;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
class FeedbackLifecycle implements MemberDataLifecycle {

    static final int DAILY_LIMIT = 5;
    static final Duration CLEANUP_GRACE = Duration.ofMinutes(10);
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final FeedbackRepository repository;
    private final FeedbackAttachmentRepository attachments;
    private final FeedbackQuotaRepository quotas;

    FeedbackLifecycle(final FeedbackRepository repository, final FeedbackAttachmentRepository attachments,
                      final FeedbackQuotaRepository quotas) {
        this.repository = repository;
        this.attachments = attachments;
        this.quotas = quotas;
    }

    @Override
    public void merge(final Long source, final Long target, final LocalDateTime mergedAt) {
        quotas.mergeQuota(source, target, quotaDate(mergedAt), DAILY_LIMIT);
        repository.moveReceivedSubmissions(source, target, mergedAt);
        withdraw(source, mergedAt);
    }

    @Override
    public void withdraw(final Long memberId, final LocalDateTime withdrawnAt) {
        repository.hideMemberSubmissions(memberId, withdrawnAt);
        attachments.queueHiddenMemberAttachments(memberId, withdrawnAt, CLEANUP_GRACE.toSeconds());
    }

    public void expire(final long feedbackId, final LocalDateTime now) {
        if (repository.hideExpired(feedbackId, now)) {
            attachments.queueHiddenSubmission(feedbackId, now, CLEANUP_GRACE.toSeconds());
        }
    }

    public void finishCleanup(final long attemptId) {
        attachments.finishCleanup(attemptId);
    }

    static LocalDate quotaDate(final LocalDateTime utc) {
        return utc.atOffset(ZoneOffset.UTC).atZoneSameInstant(SEOUL).toLocalDate();
    }

    static long secondsUntilNextQuotaDay(final LocalDateTime utc) {
        var seoul = utc.atOffset(ZoneOffset.UTC).atZoneSameInstant(SEOUL);
        Duration remaining = Duration.between(seoul, seoul.toLocalDate().plusDays(1).atStartOfDay(SEOUL));
        return Math.max(1, remaining.toSeconds() + (remaining.getNano() == 0 ? 0 : 1));
    }
}
