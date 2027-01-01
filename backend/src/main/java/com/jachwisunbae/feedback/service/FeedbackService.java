package com.jachwisunbae.feedback.service;

import static com.jachwisunbae.common.exception.errorcode.ErrorCode.ACCESS_TOKEN_INVALID;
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

    private static final int RETENTION_DAYS = 180;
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
        var result = transactions.execute(tx -> prepareSubmission(memberId, command, fingerprint));
        return switch (result) {
            case Received received -> received.receipt();
            case Upload upload -> uploadAndReceive(memberId, command, upload);
        };
    }

    private Submission prepareSubmission(final long memberId, final SubmitFeedbackCommand command,
                                         final byte[] fingerprint) {
        lockMember(memberId);
        LocalDateTime now = now();
        var existingSubmission = feedbacks.findForUpdate(command.submissionId());
        if (existingSubmission.isPresent()) {
            return retry(existingSubmission.get(), memberId, fingerprint, now);
        }

        long feedbackId = insert(memberId, command.submissionId(), fingerprint, now);
        if (command.screenshots().isEmpty()) {
            return new Received(receive(feedbackId, 0, command.feedback(), now));
        }
        return beginUpload(feedbackId, 1, now);
    }

    private Submission retry(final FeedbackSubmission submission, final long memberId, final byte[] fingerprint,
                             final LocalDateTime now) {
        submission.validateRetry(memberId, fingerprint, now);
        if (submission.receivedAt() != null) {
            var receivedAt = submission.receivedAt().toInstant(ZoneOffset.UTC);
            return new Received(new FeedbackReceipt(submission.id(), receivedAt, true));
        }
        // 첨부 없는 의견은 한 트랜잭션에서 접수되므로 미완료 상태로 남지 않는다.
        return beginUpload(submission.id(), submission.uploadNo() + 1, now);
    }

    private Upload beginUpload(final long feedbackId, final int uploadNo, final LocalDateTime now) {
        feedbacks.beginUpload(feedbackId, uploadNo, now.plus(UPLOAD_TIMEOUT), now);
        return new Upload(feedbackId, uploadNo);
    }

    private FeedbackReceipt uploadAndReceive(final long memberId, final SubmitFeedbackCommand command,
                                             final Upload upload) {
        try {
            uploadFiles(command.screenshots(), upload);
            return transactions.execute(tx -> {
                lockMember(memberId);
                var receipt = receive(upload.feedbackId(), upload.uploadNo(), command.feedback(), now());
                attachments.keep(upload.feedbackId(), upload.uploadNo());
                return receipt;
            });
        } catch (RuntimeException failure) {
            cancelUpload(upload, failure);
            throw failure;
        }
    }

    private void cancelUpload(final Upload upload, final RuntimeException failure) {
        try {
            feedbacks.cancelUpload(upload.feedbackId(), upload.uploadNo(), now());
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
            List<FeedbackImage> images = prepareImages(files, upload);
            for (int index = 0; index < images.size(); index++) {
                var image = images.get(index);
                var file = image.attachment();
                // 업로드가 중단돼도 정리할 수 있도록 S3 저장 전에 삭제 일정을 기록한다.
                if (!attachments.insert(upload.feedbackId(), upload.uploadNo(), index + 1, file, now())) {
                    throw uploadExpired();
                }
                storage.upload(file.key(), file.mediaType(), image.bytes());
            }
        } finally {
            imageWorkers.release();
        }
    }

    private List<FeedbackImage> prepareImages(final List<byte[]> files, final Upload upload) {
        List<FeedbackImage> images = new ArrayList<>();
        for (int index = 0; index < files.size(); index++) {
            String key = storage.key(upload.feedbackId(), upload.uploadNo(), index + 1);
            images.add(FeedbackImage.sanitize(files.get(index), index, key));
        }
        return images;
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

    private record Upload(long feedbackId, int uploadNo) implements Submission {
    }
}
