package com.jachwisunbae.feedback.service;

import static com.jachwisunbae.common.exception.errorcode.ErrorCode.ACCESS_TOKEN_INVALID;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_DAILY_LIMIT_EXCEEDED;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_NOT_AVAILABLE;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_SUBMISSION_FAILED;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_SUBMISSION_IN_PROGRESS;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_SUBMISSION_MISMATCH;

import com.jachwisunbae.common.exception.client.AuthenticationFailedException;
import com.jachwisunbae.common.exception.client.BusinessRuleViolationException;
import com.jachwisunbae.common.exception.client.RateLimitExceededException;
import com.jachwisunbae.common.exception.client.ResourceNotFoundException;
import com.jachwisunbae.common.exception.server.InternalSystemException;
import com.jachwisunbae.feedback.domain.FeedbackAttachment;
import com.jachwisunbae.feedback.domain.FeedbackSubmission;
import com.jachwisunbae.feedback.repository.FeedbackAttachmentRepository;
import com.jachwisunbae.feedback.repository.FeedbackQuotaRepository;
import com.jachwisunbae.feedback.repository.FeedbackRepository;
import com.jachwisunbae.feedback.service.dto.command.SubmitFeedbackCommand;
import com.jachwisunbae.feedback.service.dto.result.FeedbackReceipt;
import com.jachwisunbae.member.repository.MemberRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

// 다른 제출 ID의 신규 접수가 같은 갭 락을 잡지 않도록 한다.
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class FeedbackReceptionService {

    private static final Duration LEASE = Duration.ofMinutes(3);

    private final FeedbackRepository submissions;
    private final FeedbackAttachmentRepository attachments;
    private final FeedbackQuotaRepository quotas;
    private final MemberRepository members;
    private final Clock clock;

    public FeedbackReceptionService(final FeedbackRepository submissions, final FeedbackAttachmentRepository attachments,
                                    final FeedbackQuotaRepository quotas, final MemberRepository members,
                                    final Clock clock) {
        this.submissions = submissions;
        this.attachments = attachments;
        this.quotas = quotas;
        this.members = members;
        this.clock = clock;
    }

    public FeedbackReceipt receiveWithoutAttachments(final long memberId, final SubmitFeedbackCommand command,
                                                     final byte[] fingerprint) {
        lockMember(memberId);
        LocalDateTime now = now();
        var existing = findMatchingSubmission(memberId, command.submissionId(), fingerprint, now);
        if (existing.isPresent() && existing.get().isReceived()) {
            return replay(existing.get());
        }

        LocalDate quotaDate = checkQuota(memberId, now);
        long feedbackId = existing.map(FeedbackSubmission::id)
                .orElseGet(() -> insertPendingSubmission(memberId, command.submissionId(), fingerprint, now));
        return recordReceipt(memberId, command, feedbackId, quotaDate, now);
    }

    public Reservation reserveWithAttachments(final long memberId, final String submissionId, final byte[] fingerprint) {
        lockMember(memberId);
        LocalDateTime now = now();
        var existing = findMatchingSubmission(memberId, submissionId, fingerprint, now);
        if (existing.isEmpty()) {
            checkQuota(memberId, now);
            long id = insertPendingSubmission(memberId, submissionId, fingerprint, now);
            return reserveAttempt(id, 1, now);
        }

        FeedbackSubmission submission = existing.get();
        if (submission.isReceived()) {
            return new Replayed(replay(submission));
        }

        checkQuota(memberId, now);
        attachments.lockWritingAttempt(submission.id()).ifPresent(attempt -> {
            if (attempt.isActiveAt(now)) {
                throw new BusinessRuleViolationException(FEEDBACK_SUBMISSION_IN_PROGRESS, "같은 의견을 이미 접수 중입니다.");
            }
            attachments.abandon(attempt.id(), now.plus(FeedbackLifecycle.CLEANUP_GRACE));
        });
        return reserveAttempt(submission.id(), submission.lastAttempt() + 1, now);
    }

    public void registerAttachments(final long memberId, final String submissionId, final Reserved reservation,
                                    final List<FeedbackAttachment> files) {
        verifyReservation(memberId, submissionId, reservation);
        attachments.insertAttachments(reservation.attemptId(), files);
    }

    public FeedbackReceipt completeWithAttachments(final long memberId, final SubmitFeedbackCommand command,
                                                   final Reserved reservation) {
        verifyReservation(memberId, command.submissionId(), reservation);
        LocalDateTime now = now();
        LocalDate quotaDate = checkQuota(memberId, now);
        attachments.markAttemptCommitted(reservation.attemptId());
        return recordReceipt(memberId, command, reservation.feedbackId(), quotaDate, now);
    }

    public void abandon(final Reserved reservation) {
        attachments.abandon(reservation.attemptId(), now().plus(FeedbackLifecycle.CLEANUP_GRACE));
    }

    private Optional<FeedbackSubmission> findMatchingSubmission(final long memberId, final String submissionId,
                                                               final byte[] fingerprint, final LocalDateTime now) {
        return submissions.lockSubmission(submissionId).map(submission -> {
            if (!submission.accessibleTo(memberId, now)) {
                throw unavailable();
            }
            if (!submission.matchesFingerprint(fingerprint)) {
                throw new BusinessRuleViolationException(FEEDBACK_SUBMISSION_MISMATCH, "제출 식별자에 해당하는 요청이 일치하지 않습니다.");
            }
            return submission;
        });
    }

    private long insertPendingSubmission(final long memberId, final String submissionId, final byte[] fingerprint,
                                         final LocalDateTime now) {
        try {
            return submissions.insertPendingSubmission(memberId, submissionId, fingerprint, now);
        } catch (DuplicateKeyException exception) {
            // 다른 회원의 동시 요청이 전역 고유 ID를 먼저 선점했다.
            throw unavailable();
        }
    }

    private FeedbackReceipt replay(final FeedbackSubmission submission) {
        return new FeedbackReceipt(submission.id(), submission.receivedAt().toInstant(ZoneOffset.UTC), true);
    }

    private Reserved reserveAttempt(final long feedbackId, final int number, final LocalDateTime now) {
        var attempt = attachments.reserveUpload(feedbackId, number, now, now.plus(LEASE));
        return new Reserved(feedbackId, attempt.id(), attempt.number());
    }

    private FeedbackReceipt recordReceipt(final long memberId, final SubmitFeedbackCommand command,
                                          final long feedbackId, final LocalDate quotaDate, final LocalDateTime now) {
        quotas.addReceipt(memberId, quotaDate);
        submissions.markReceived(feedbackId, command.feedback(), now, FeedbackSubmission.expirationFrom(now));
        return new FeedbackReceipt(feedbackId, now.toInstant(ZoneOffset.UTC), false);
    }

    private void verifyReservation(final long memberId, final String submissionId, final Reserved reservation) {
        lockMember(memberId);
        submissions.lockSubmission(submissionId)
                .filter(submission -> submission.isPendingFor(memberId))
                .orElseThrow(FeedbackReceptionService::unavailable);
        attachments.lockWritingAttempt(reservation.feedbackId())
                .filter(attempt -> attempt.id() == reservation.attemptId() && attempt.isActiveAt(now()))
                .orElseThrow(() -> new InternalSystemException(FEEDBACK_SUBMISSION_FAILED, "유효한 업로드 시도를 찾을 수 없습니다."));
    }

    private static ResourceNotFoundException unavailable() {
        return new ResourceNotFoundException(FEEDBACK_NOT_AVAILABLE, "접수 가능한 의견을 찾을 수 없습니다.");
    }

    private void lockMember(final long memberId) {
        members.findByIdForUpdate(memberId)
                .orElseThrow(() -> new AuthenticationFailedException(ACCESS_TOKEN_INVALID, "유효한 회원을 찾을 수 없습니다."));
    }

    private LocalDate checkQuota(final long memberId, final LocalDateTime now) {
        LocalDate date = FeedbackLifecycle.quotaDate(now);
        if (quotas.receivedCount(memberId, date) >= FeedbackLifecycle.DAILY_LIMIT) {
            throw new RateLimitExceededException(FEEDBACK_DAILY_LIMIT_EXCEEDED, "일일 의견 접수 한도 초과",
                    FeedbackLifecycle.secondsUntilNextQuotaDay(now));
        }
        return date;
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
    }

    sealed interface Reservation permits Reserved, Replayed {
    }

    record Reserved(long feedbackId, long attemptId, int attemptNumber) implements Reservation {
    }

    record Replayed(FeedbackReceipt receipt) implements Reservation {
    }
}
