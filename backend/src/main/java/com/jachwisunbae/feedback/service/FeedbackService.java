package com.jachwisunbae.feedback.service;

import static com.jachwisunbae.common.exception.errorcode.ErrorCode.ACCESS_TOKEN_INVALID;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_DAILY_LIMIT_EXCEEDED;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_NOT_AVAILABLE;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_REQUEST_LIMIT_EXCEEDED;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_SUBMISSION_FAILED;

import com.jachwisunbae.common.exception.client.AuthenticationFailedException;
import com.jachwisunbae.common.exception.client.RateLimitExceededException;
import com.jachwisunbae.common.exception.client.ResourceNotFoundException;
import com.jachwisunbae.common.exception.server.InternalSystemException;
import com.jachwisunbae.feedback.domain.Feedback;
import com.jachwisunbae.feedback.domain.FeedbackSubmission;
import com.jachwisunbae.feedback.repository.FeedbackAttachmentRepository;
import com.jachwisunbae.feedback.repository.FeedbackRepository;
import com.jachwisunbae.feedback.service.dto.command.SubmitFeedbackCommand;
import com.jachwisunbae.feedback.service.dto.result.FeedbackReceipt;
import com.jachwisunbae.feedback.storage.FeedbackStorage;
import com.jachwisunbae.member.repository.MemberRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Semaphore;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class FeedbackService {

    private static final int DAILY_LIMIT = 5;
    private static final int RETENTION_DAYS = 180;
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final Duration UPLOAD_TIMEOUT = Duration.ofMinutes(3);

    private final FeedbackRepository feedbacks;
    private final FeedbackAttachmentRepository attachments;
    private final MemberRepository members;
    private final FeedbackStorage storage;
    private final Clock clock;
    private final TransactionTemplate transactions;
    private final Semaphore imageWorkers = new Semaphore(2);

    public FeedbackService(final FeedbackRepository feedbacks, final FeedbackAttachmentRepository attachments,
                           final MemberRepository members, final FeedbackStorage storage, final Clock clock,
                           final PlatformTransactionManager manager) {
        this.feedbacks = feedbacks;
        this.attachments = attachments;
        this.members = members;
        this.storage = storage;
        this.clock = clock;
        this.transactions = new TransactionTemplate(manager);
        // 서로 다른 신규 제출의 INSERT가 같은 갭 락을 두고 경합하지 않게 한다.
        transactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public FeedbackReceipt submit(final long memberId, final SubmitFeedbackCommand command) {
        byte[] fingerprint = command.fingerprint();
        var result = transactions.execute(tx -> start(memberId, command, fingerprint));
        return switch (result) {
            case Received received -> received.receipt();
            case Upload upload -> uploadAndReceive(memberId, command, upload);
        };
    }

    private Submission start(final long memberId, final SubmitFeedbackCommand command, final byte[] fingerprint) {
        lockMember(memberId);
        LocalDateTime now = now();
        var existing = feedbacks.findForUpdate(command.submissionId());
        if (existing.isPresent()) {
            var row = existing.get();
            row.validateRetry(memberId, fingerprint, now);
            if (row.receivedAt() != null) {
                return new Received(new FeedbackReceipt(row.id(), row.receivedAt().toInstant(ZoneOffset.UTC), true));
            }
        }

        checkQuota(memberId, now);
        long id = existing.map(FeedbackSubmission::id)
                .orElseGet(() -> insert(memberId, command.submissionId(), fingerprint, now));
        if (command.screenshots().isEmpty()) {
            return new Received(receive(id, 0, command.feedback(), now));
        }
        int number = existing.map(FeedbackSubmission::uploadNo).orElse(0) + 1;
        LocalDateTime until = now.plus(UPLOAD_TIMEOUT);
        feedbacks.beginUpload(id, number, until, now);
        return new Upload(id, number);
    }

    private FeedbackReceipt uploadAndReceive(final long memberId, final SubmitFeedbackCommand command,
                                             final Upload upload) {
        try {
            uploadFiles(command.screenshots(), upload);
            return transactions.execute(tx -> {
                lockMember(memberId);
                LocalDateTime now = now();
                checkQuota(memberId, now);
                var receipt = receive(upload.id(), upload.number(), command.feedback(), now);
                attachments.keep(upload.id(), upload.number());
                return receipt;
            });
        } catch (RuntimeException failure) {
            cancelUpload(upload, failure);
            throw failure;
        }
    }

    private void cancelUpload(final Upload upload, final RuntimeException failure) {
        try {
            feedbacks.cancelUpload(upload.id(), upload.number(), now());
        } catch (DataAccessException cleanupFailure) {
            // 취소에 실패해도 파일 등록 시 설정한 삭제 일정은 남아 있다.
            failure.addSuppressed(cleanupFailure);
        }
    }

    private void uploadFiles(final List<byte[]> files, final Upload upload) {
        if (!imageWorkers.tryAcquire()) {
            throw new RateLimitExceededException(FEEDBACK_REQUEST_LIMIT_EXCEEDED, "이미지 처리 한도 초과", 5L);
        }
        try {
            List<FeedbackImage> images = new ArrayList<>();
            for (int index = 0; index < files.size(); index++) {
                String key = storage.key(upload.id(), upload.number(), index + 1);
                images.add(FeedbackImage.sanitize(files.get(index), index, key));
            }
            for (int index = 0; index < images.size(); index++) {
                var image = images.get(index);
                var file = image.attachment();
                // 업로드가 중단돼도 정리할 수 있도록 S3 저장 전에 삭제 일정을 기록한다.
                if (!attachments.insert(upload.id(), upload.number(), index + 1, file, now())) {
                    throw uploadExpired();
                }
                storage.upload(file.key(), file.mediaType(), image.bytes());
            }
        } finally {
            imageWorkers.release();
        }
    }

    private FeedbackReceipt receive(final long id, final int uploadNo, final Feedback feedback,
                                    final LocalDateTime now) {
        if (!feedbacks.receive(id, uploadNo, feedback, now, now.plusDays(RETENTION_DAYS))) {
            throw uploadExpired();
        }
        return new FeedbackReceipt(id, now.toInstant(ZoneOffset.UTC), false);
    }

    private long insert(final long memberId, final String submissionId, final byte[] fingerprint,
                        final LocalDateTime now) {
        try {
            return feedbacks.insert(memberId, submissionId, fingerprint, now);
        } catch (DuplicateKeyException exception) {
            throw new ResourceNotFoundException(FEEDBACK_NOT_AVAILABLE, "접수 가능한 의견을 찾을 수 없습니다.");
        }
    }

    private void checkQuota(final long memberId, final LocalDateTime now) {
        var today = now.atOffset(ZoneOffset.UTC).atZoneSameInstant(SEOUL).toLocalDate();
        LocalDateTime start = today.atStartOfDay(SEOUL).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        LocalDateTime end = start.plusDays(1);
        if (feedbacks.countReceived(memberId, start, end) >= DAILY_LIMIT) {
            long retryAfter = Duration.between(now.truncatedTo(ChronoUnit.SECONDS), end).toSeconds();
            throw new RateLimitExceededException(FEEDBACK_DAILY_LIMIT_EXCEEDED, "일일 의견 접수 한도 초과", retryAfter);
        }
    }

    private void lockMember(final long memberId) {
        members.findByIdForUpdate(memberId)
                .orElseThrow(() -> new AuthenticationFailedException(ACCESS_TOKEN_INVALID, "유효한 회원을 찾을 수 없습니다."));
    }

    private InternalSystemException uploadExpired() {
        return new InternalSystemException(FEEDBACK_SUBMISSION_FAILED, "유효한 업로드를 찾을 수 없습니다.");
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
    }

    private sealed interface Submission permits Received, Upload {
    }

    private record Received(FeedbackReceipt receipt) implements Submission {
    }

    private record Upload(long id, int number) implements Submission {
    }
}
