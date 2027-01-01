package com.jachwisunbae.feedback.service;

import static com.jachwisunbae.common.exception.errorcode.ErrorCode.ACCESS_TOKEN_INVALID;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_NOT_AVAILABLE;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_SUBMISSION_MISMATCH;

import com.jachwisunbae.common.exception.client.AuthenticationFailedException;
import com.jachwisunbae.common.exception.client.BusinessRuleViolationException;
import com.jachwisunbae.common.exception.client.ResourceNotFoundException;
import com.jachwisunbae.feedback.domain.Feedback;
import com.jachwisunbae.feedback.domain.FeedbackStatus;
import com.jachwisunbae.feedback.repository.FeedbackRepository;
import com.jachwisunbae.feedback.repository.FeedbackRepository.Entry;
import com.jachwisunbae.member.repository.MemberRepository;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FeedbackService {

    private static final int RETENTION_DAYS = 180;
    public static final int PAGE_SIZE = 20;

    private final FeedbackRepository feedbacks;
    private final MemberRepository members;
    private final Clock clock;

    public FeedbackService(final FeedbackRepository feedbacks, final MemberRepository members, final Clock clock) {
        this.feedbacks = feedbacks;
        this.members = members;
        this.clock = clock;
    }

    @Transactional
    public boolean submit(final long memberId, final UUID id, final Feedback feedback) {
        members.findByIdForUpdate(memberId)
                .orElseThrow(() -> new AuthenticationFailedException(ACCESS_TOKEN_INVALID, "유효한 회원을 찾을 수 없습니다."));
        try {
            feedbacks.insert(id, memberId, feedback, LocalDateTime.now(clock));
            return true;
        } catch (DuplicateKeyException exception) {
            var existing = feedbacks.findOwned(id, memberId, cutoff()).orElseThrow(this::notAvailable);
            if (existing.type() != feedback.type() || !existing.content().equals(feedback.content())) {
                throw new BusinessRuleViolationException(FEEDBACK_SUBMISSION_MISMATCH, "같은 식별자의 의견 내용이 다릅니다.");
            }
            return false;
        }
    }

    public List<Entry> findMine(final long memberId, final int page) {
        return feedbacks.findByMember(memberId, cutoff(), PAGE_SIZE, (long) page * PAGE_SIZE);
    }

    public List<Entry> findAll(final int page) {
        return feedbacks.findAll(cutoff(), PAGE_SIZE, (long) page * PAGE_SIZE);
    }

    public Entry findById(final UUID id) {
        return feedbacks.findById(id, cutoff()).orElseThrow(this::notAvailable);
    }

    public void updateStatus(final UUID id, final FeedbackStatus status) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (!feedbacks.updateStatus(id, status, now, now.minusDays(RETENTION_DAYS))) {
            throw notAvailable();
        }
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1H")
    public void deleteExpired() {
        feedbacks.deleteExpired(cutoff());
    }

    private LocalDateTime cutoff() {
        return LocalDateTime.now(clock).minusDays(RETENTION_DAYS);
    }

    private ResourceNotFoundException notAvailable() {
        return new ResourceNotFoundException(FEEDBACK_NOT_AVAILABLE, "조회할 수 있는 의견이 없습니다.");
    }
}
