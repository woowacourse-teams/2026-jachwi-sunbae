package com.jachwisunbae.feedback.service;

import static com.jachwisunbae.common.exception.errorcode.ErrorCode.ACCESS_TOKEN_INVALID;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_DAILY_LIMIT_EXCEEDED;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_NOT_AVAILABLE;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_SUBMISSION_FAILED;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_SUBMISSION_IN_PROGRESS;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_SUBMISSION_MISMATCH;

import com.jachwisunbae.feedback.domain.FeedbackAttachment;
import com.jachwisunbae.feedback.domain.FeedbackSubmission;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class FeedbackReception {

    private static final Duration LEASE = Duration.ofMinutes(3);

    private final FeedbackRepository repository;
    private final MemberRepository members;
    private final TransactionTemplate transactions;
    private final Clock clock;

    FeedbackReception(final FeedbackRepository repository, final MemberRepository members,
                      final PlatformTransactionManager transactionManager, final Clock clock) {
        this.repository = repository;
        this.members = members;
        this.transactions = new TransactionTemplate(transactionManager);
        // 존재하지 않는 제출 ID 조회가 다른 신규 제출과 갭 락을 공유하지 않게 한다.
        this.transactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.clock = clock;
    }

    sealed interface Reservation permits Reserved, Replayed {
    }

    record Reserved(long feedbackId, long attemptId, int attemptNumber) implements Reservation {
    }

    record Replayed(FeedbackReceipt receipt) implements Reservation {
    }

    FeedbackReceipt receiveWithoutAttachments(final long memberId, final SubmitFeedbackCommand command,
                                              final byte[] fingerprint) {
        return transactions.execute(status -> {
            lockMember(memberId);
            LocalDateTime now = now();
            var existing = findMatchingSubmission(memberId, command.submissionId(), fingerprint, now);
            var received = existing.filter(FeedbackSubmission::isReceived);
            if (received.isPresent()) {
                return replay(received.get());
            }

            LocalDate quotaDate = checkQuota(memberId, now);
            long feedbackId = existing.map(FeedbackSubmission::id)
                    .orElseGet(() -> insertPendingSubmission(memberId, command.submissionId(), fingerprint, now));
            return recordReceipt(memberId, command, feedbackId, quotaDate, now);
        });
    }

    Reservation reserveWithAttachments(final long memberId, final String submissionId, final byte[] fingerprint) {
        return transactions.execute(status -> reserveInTransaction(memberId, submissionId, fingerprint));
    }

    private Reservation reserveInTransaction(final long memberId, final String submissionId, final byte[] fingerprint) {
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
        repository.lockWritingAttempt(submission.id()).ifPresent(attempt -> {
            if (attempt.isActiveAt(now)) {
                throw new FeedbackException(FEEDBACK_SUBMISSION_IN_PROGRESS);
            }
            repository.abandon(attempt.id(), now.plus(FeedbackLifecycle.CLEANUP_GRACE));
        });
        return reserveAttempt(submission.id(), submission.lastAttempt() + 1, now);
    }

    private Optional<FeedbackSubmission> findMatchingSubmission(final long memberId, final String submissionId,
                                                               final byte[] fingerprint, final LocalDateTime now) {
        return repository.lockSubmission(submissionId).map(submission -> {
            if (!submission.accessibleTo(memberId, now)) {
                throw new FeedbackException(FEEDBACK_NOT_AVAILABLE);
            }
            if (!submission.matchesFingerprint(fingerprint)) {
                throw new FeedbackException(FEEDBACK_SUBMISSION_MISMATCH);
            }
            return submission;
        });
    }

    private long insertPendingSubmission(final long memberId, final String submissionId, final byte[] fingerprint,
                                         final LocalDateTime now) {
        try {
            return repository.insertPendingSubmission(memberId, submissionId, fingerprint, now);
        } catch (DuplicateKeyException exception) {
            // 다른 회원의 동시 요청이 전역 고유 ID를 먼저 선점했다.
            throw new FeedbackException(FEEDBACK_NOT_AVAILABLE);
        }
    }

    private FeedbackReceipt replay(final FeedbackSubmission submission) {
        return new FeedbackReceipt(submission.id(), submission.receivedAt().toInstant(ZoneOffset.UTC), true);
    }

    private Reserved reserveAttempt(final long feedbackId, final int number, final LocalDateTime now) {
        var attempt = repository.reserveUpload(feedbackId, number, now, now.plus(LEASE));
        return new Reserved(feedbackId, attempt.id(), attempt.number());
    }

    void registerAttachments(final long memberId, final String submissionId, final Reserved reservation,
                             final List<FeedbackAttachment> attachments) {
        transactions.executeWithoutResult(status -> {
            verifyReservation(memberId, submissionId, reservation);
            repository.insertAttachments(reservation.attemptId(), attachments);
        });
    }

    FeedbackReceipt completeWithAttachments(final long memberId, final SubmitFeedbackCommand command,
                                            final Reserved reservation) {
        return transactions.execute(status -> {
            verifyReservation(memberId, command.submissionId(), reservation);
            LocalDateTime now = now();
            LocalDate quotaDate = checkQuota(memberId, now);
            repository.markAttemptCommitted(reservation.attemptId());
            return recordReceipt(memberId, command, reservation.feedbackId(), quotaDate, now);
        });
    }

    private FeedbackReceipt recordReceipt(final long memberId, final SubmitFeedbackCommand command,
                                          final long feedbackId, final LocalDate quotaDate, final LocalDateTime now) {
        repository.addReceipt(memberId, quotaDate);
        repository.markReceived(feedbackId, command.type(), command.content(), now, FeedbackSubmission.expirationFrom(now));
        return new FeedbackReceipt(feedbackId, now.toInstant(ZoneOffset.UTC), false);
    }

    void abandon(final Reserved reservation) {
        repository.abandon(reservation.attemptId(), now().plus(FeedbackLifecycle.CLEANUP_GRACE));
    }

    private void verifyReservation(final long memberId, final String submissionId, final Reserved reservation) {
        lockMember(memberId);
        repository.lockSubmission(submissionId)
                .filter(submission -> submission.isPendingFor(memberId))
                .orElseThrow(() -> new FeedbackException(FEEDBACK_NOT_AVAILABLE));
        repository.lockWritingAttempt(reservation.feedbackId())
                .filter(attempt -> attempt.id() == reservation.attemptId() && attempt.isActiveAt(now()))
                .orElseThrow(() -> new FeedbackException(FEEDBACK_SUBMISSION_FAILED));
    }

    private void lockMember(final long memberId) {
        members.findByIdForUpdate(memberId).orElseThrow(() -> new FeedbackException(ACCESS_TOKEN_INVALID));
    }

    private LocalDate checkQuota(final long memberId, final LocalDateTime now) {
        LocalDate date = FeedbackLifecycle.quotaDate(now);
        if (repository.receivedCount(memberId, date) >= 5) {
            throw new FeedbackException(FEEDBACK_DAILY_LIMIT_EXCEEDED, List.of(),
                    FeedbackLifecycle.secondsUntilNextQuotaDay(now));
        }
        return date;
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
    }
}
