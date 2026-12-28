package com.jachwisunbae.feedback.service;

import com.jachwisunbae.feedback.repository.FeedbackRepository;
import com.jachwisunbae.member.repository.MemberDataLifecycle;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.springframework.stereotype.Service;

@Service
class FeedbackLifecycle implements MemberDataLifecycle {

    static final Duration CLEANUP_GRACE = Duration.ofMinutes(10);
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final FeedbackRepository repository;

    FeedbackLifecycle(final FeedbackRepository repository) {
        this.repository = repository;
    }

    @Override
    public void merge(final Long source, final Long target, final LocalDateTime mergedAt) {
        repository.mergeQuota(source, target, quotaDate(mergedAt));
        repository.moveReceivedSubmissions(source, target, mergedAt);
        withdraw(source, mergedAt);
    }

    @Override
    public void withdraw(final Long memberId, final LocalDateTime withdrawnAt) {
        repository.hideMemberSubmissions(memberId, withdrawnAt, CLEANUP_GRACE.toSeconds());
    }

    void expire(final long feedbackId, final LocalDateTime now) {
        repository.hideExpired(feedbackId, now, CLEANUP_GRACE.toSeconds());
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
