package com.jachwisunbae.feedback.service;

import static com.jachwisunbae.common.exception.errorcode.ErrorCode.ACCESS_TOKEN_INVALID;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_DAILY_LIMIT_EXCEEDED;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_NOT_AVAILABLE;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_REQUEST_LIMIT_EXCEEDED;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_SUBMISSION_FAILED;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_SUBMISSION_IN_PROGRESS;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_SUBMISSION_MISMATCH;

import com.jachwisunbae.feedback.repository.FeedbackRepository;
import com.jachwisunbae.feedback.repository.FeedbackRepository.Attachment;
import com.jachwisunbae.feedback.repository.FeedbackRepository.Attempt;
import com.jachwisunbae.feedback.repository.FeedbackRepository.Submission;
import com.jachwisunbae.feedback.storage.FeedbackStorage;
import com.jachwisunbae.member.repository.MemberRepository;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Semaphore;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class FeedbackService {

    static final Duration CLEANUP_GRACE = Duration.ofMinutes(10);
    static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final Duration LEASE = Duration.ofMinutes(3);

    private final FeedbackRepository repository;
    private final MemberRepository members;
    private final FeedbackStorage storage;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final Semaphore imageWorkers = new Semaphore(2);

    public FeedbackService(final FeedbackRepository repository, final MemberRepository members,
                           final FeedbackStorage storage, final PlatformTransactionManager transactionManager, final Clock clock) {
        this.repository = repository;
        this.members = members;
        this.storage = storage;
        this.transactions = new TransactionTemplate(transactionManager);
        // 조회한 UUID가 아직 없을 때 다른 신규 제출과 불필요한 갭 락을 공유하지 않는다.
        this.transactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.clock = clock;
    }

    public record Command(String submissionId, String type, String content, List<byte[]> screenshots) {
    }

    public record Receipt(long feedbackId, Instant receivedAt, boolean replay) {
    }

    private record Claim(long feedbackId, Attempt attempt, Receipt receipt) {
    }

    public Receipt submit(final long memberId, final Command command) {
        byte[] fingerprint = fingerprint(command);
        Claim claim;
        try {
            claim = transactions.execute(status -> reserve(memberId, command.submissionId(), fingerprint));
        } catch (DuplicateKeyException exception) {
            // 다른 회원의 동시 요청이 전역 고유 ID를 먼저 선점한 경우다.
            throw new FeedbackException(FEEDBACK_NOT_AVAILABLE);
        }
        if (claim.receipt() != null) {
            return claim.receipt();
        }
        try {
            return uploadAndComplete(memberId, command, claim);
        } catch (RuntimeException exception) {
            // 커밋 응답만 유실된 경우의 완료 시도는 abandon의 상태 조건으로 보호한다.
            try {
                repository.abandon(claim.attempt().id(), now().plus(CLEANUP_GRACE));
            } catch (RuntimeException ignored) {
                // DB 장애에서 남은 시도는 임대 만료 정리가 다시 처리한다.
            }
            if (exception instanceof FeedbackException feedbackException) {
                throw feedbackException;
            }
            throw new FeedbackException(FEEDBACK_SUBMISSION_FAILED);
        }
    }

    private Claim reserve(final long memberId, final String submissionId, final byte[] fingerprint) {
        lockMember(memberId);
        LocalDateTime now = now();
        var existing = repository.lockSubmission(submissionId);
        if (existing.isPresent()) {
            Submission submission = existing.get();
            if (submission.memberId() != memberId || submission.state().equals("HIDDEN")
                    || (submission.expiresAt() != null && !submission.expiresAt().isAfter(now))) {
                throw new FeedbackException(FEEDBACK_NOT_AVAILABLE);
            }
            if (!MessageDigest.isEqual(submission.fingerprint(), fingerprint)) {
                throw new FeedbackException(FEEDBACK_SUBMISSION_MISMATCH);
            }
            if (submission.state().equals("RECEIVED")) {
                return new Claim(submission.id(), null,
                        new Receipt(submission.id(), submission.receivedAt().toInstant(ZoneOffset.UTC), true));
            }
        }
        checkQuota(memberId, now);
        long id = existing.map(Submission::id)
                .orElseGet(() -> repository.insertSubmission(memberId, submissionId, fingerprint, now));
        repository.lockWritingAttempt(id).ifPresent(attempt -> {
            if (attempt.leaseUntil().isAfter(now)) {
                throw new FeedbackException(FEEDBACK_SUBMISSION_IN_PROGRESS);
            }
            repository.abandon(attempt.id(), now.plus(CLEANUP_GRACE));
        });
        int next = existing.map(Submission::lastAttempt).orElse(0) + 1;
        return new Claim(id, repository.reserve(id, next, now, now.plus(LEASE)), null);
    }

    private Receipt uploadAndComplete(final long memberId, final Command command, final Claim claim) {
        if (command.screenshots().isEmpty()) {
            return complete(memberId, command, claim);
        }
        if (!imageWorkers.tryAcquire()) {
            throw new FeedbackException(FEEDBACK_REQUEST_LIMIT_EXCEEDED, List.of(), 5L);
        }
        List<FeedbackImage> images = new ArrayList<>();
        try {
            for (int i = 0; i < command.screenshots().size(); i++) {
                images.add(FeedbackImage.sanitize(command.screenshots().get(i), i));
            }
            List<Attachment> attachments = new ArrayList<>();
            for (int i = 0; i < images.size(); i++) {
                FeedbackImage image = images.get(i);
                attachments.add(new Attachment(image.mediaType(), image.size(),
                        storage.key(claim.feedbackId(), claim.attempt().number(), i + 1)));
            }
            transactions.executeWithoutResult(status -> {
                verifyClaim(memberId, command, claim);
                repository.insertAttachments(claim.attempt().id(), attachments);
            });
            for (int i = 0; i < images.size(); i++) {
                Attachment attachment = attachments.get(i);
                storage.upload(attachment.key(), attachment.mediaType(), images.get(i).bytes());
            }
            return complete(memberId, command, claim);
        } finally {
            imageWorkers.release();
        }
    }

    private Receipt complete(final long memberId, final Command command, final Claim claim) {
        return transactions.execute(status -> {
            verifyClaim(memberId, command, claim);
            LocalDateTime now = now();
            var date = checkQuota(memberId, now);
            repository.addReceipt(memberId, date);
            repository.commit(claim.feedbackId(), claim.attempt().id(), command.type(), command.content(), now);
            return new Receipt(claim.feedbackId(), now.toInstant(ZoneOffset.UTC), false);
        });
    }

    private void verifyClaim(final long memberId, final Command command, final Claim claim) {
        lockMember(memberId);
        repository.lockSubmission(command.submissionId())
                .filter(submission -> submission.memberId() == memberId && submission.state().equals("PENDING"))
                .orElseThrow(() -> new FeedbackException(FEEDBACK_NOT_AVAILABLE));
        repository.lockWritingAttempt(claim.feedbackId())
                .filter(attempt -> attempt.id() == claim.attempt().id() && attempt.leaseUntil().isAfter(now()))
                .orElseThrow(() -> new FeedbackException(FEEDBACK_SUBMISSION_FAILED));
    }

    private void lockMember(final long memberId) {
        members.findByIdForUpdate(memberId).orElseThrow(() -> new FeedbackException(ACCESS_TOKEN_INVALID));
    }

    private LocalDate checkQuota(final long memberId, final LocalDateTime now) {
        var seoul = now.atOffset(ZoneOffset.UTC).atZoneSameInstant(SEOUL);
        var date = seoul.toLocalDate();
        if (repository.receivedCount(memberId, date) >= 5) {
            Duration remaining = Duration.between(seoul, date.plusDays(1).atStartOfDay(SEOUL));
            long seconds = remaining.toSeconds() + (remaining.getNano() == 0 ? 0 : 1);
            throw new FeedbackException(FEEDBACK_DAILY_LIMIT_EXCEEDED, List.of(), Math.max(1, seconds));
        }
        return date;
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
    }

    private static byte[] fingerprint(final Command command) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            append(digest, command.type().getBytes(StandardCharsets.UTF_8));
            append(digest, command.content().getBytes(StandardCharsets.UTF_8));
            command.screenshots().forEach(file -> append(digest, file));
            return digest.digest();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256을 사용할 수 없습니다.");
        }
    }

    private static void append(final MessageDigest digest, final byte[] bytes) {
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
        digest.update(bytes);
    }
}
