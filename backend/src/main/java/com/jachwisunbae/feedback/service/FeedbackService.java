package com.jachwisunbae.feedback.service;

import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_REQUEST_LIMIT_EXCEEDED;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_SUBMISSION_FAILED;

import com.jachwisunbae.feedback.domain.FeedbackAttachment;
import com.jachwisunbae.feedback.service.FeedbackReception.Replayed;
import com.jachwisunbae.feedback.service.FeedbackReception.Reserved;
import com.jachwisunbae.feedback.service.dto.command.SubmitFeedbackCommand;
import com.jachwisunbae.feedback.service.dto.result.FeedbackReceipt;
import com.jachwisunbae.feedback.storage.FeedbackStorage;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Semaphore;
import org.springframework.stereotype.Service;

@Service
public class FeedbackService {

    private final FeedbackReception reception;
    private final FeedbackStorage storage;
    private final Semaphore imageWorkers = new Semaphore(2);

    public FeedbackService(final FeedbackReception reception, final FeedbackStorage storage) {
        this.reception = reception;
        this.storage = storage;
    }

    public FeedbackReceipt submit(final long memberId, final SubmitFeedbackCommand command) {
        byte[] fingerprint = fingerprint(command);
        if (command.screenshots().isEmpty()) {
            return reception.receiveWithoutAttachments(memberId, command, fingerprint);
        }
        return switch (reception.reserveWithAttachments(memberId, command.submissionId(), fingerprint)) {
            case Replayed replayed -> replayed.receipt();
            case Reserved reserved -> submitWithAttachments(memberId, command, reserved);
        };
    }

    private FeedbackReceipt submitWithAttachments(final long memberId, final SubmitFeedbackCommand command,
                                                  final Reserved reservation) {
        try {
            uploadScreenshots(memberId, command, reservation);
            return reception.completeWithAttachments(memberId, command, reservation);
        } catch (RuntimeException exception) {
            queueFailedUploadForCleanup(reservation);
            if (exception instanceof FeedbackException feedbackException) {
                throw feedbackException;
            }
            throw new FeedbackException(FEEDBACK_SUBMISSION_FAILED);
        }
    }

    private void queueFailedUploadForCleanup(final Reserved reservation) {
        try {
            // 접수 커밋의 응답만 유실된 경우 이미 완료된 시도는 정리 대상으로 바뀌지 않는다.
            reception.abandon(reservation);
        } catch (RuntimeException ignored) {
            // DB 장애에서 남은 시도는 임대 만료 정리가 다시 처리한다.
        }
    }

    private void uploadScreenshots(final long memberId, final SubmitFeedbackCommand command,
                                   final Reserved reservation) {
        if (!imageWorkers.tryAcquire()) {
            throw new FeedbackException(FEEDBACK_REQUEST_LIMIT_EXCEEDED, List.of(), 5L);
        }
        try {
            List<FeedbackImage> images = new ArrayList<>();
            List<FeedbackAttachment> attachments = new ArrayList<>();
            for (int index = 0; index < command.screenshots().size(); index++) {
                FeedbackImage image = FeedbackImage.sanitize(command.screenshots().get(index), index);
                images.add(image);
                attachments.add(new FeedbackAttachment(image.mediaType(), image.size(),
                        storage.key(reservation.feedbackId(), reservation.attemptNumber(), index + 1)));
            }
            reception.registerAttachments(memberId, command.submissionId(), reservation, attachments);
            for (int index = 0; index < images.size(); index++) {
                FeedbackAttachment attachment = attachments.get(index);
                storage.upload(attachment.key(), attachment.mediaType(), images.get(index).bytes());
            }
        } finally {
            imageWorkers.release();
        }
    }

    private static byte[] fingerprint(final SubmitFeedbackCommand command) {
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
