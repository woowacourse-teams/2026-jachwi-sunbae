package com.jachwisunbae.feedback.service;

import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_REQUEST_LIMIT_EXCEEDED;

import com.jachwisunbae.common.exception.client.RateLimitExceededException;
import com.jachwisunbae.feedback.service.FeedbackReceptionService.Received;
import com.jachwisunbae.feedback.service.FeedbackReceptionService.Reserved;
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

    private final FeedbackReceptionService reception;
    private final FeedbackStorage storage;
    private final Semaphore imageWorkers = new Semaphore(2);

    public FeedbackService(final FeedbackReceptionService reception, final FeedbackStorage storage) {
        this.reception = reception;
        this.storage = storage;
    }

    public FeedbackReceipt submit(final long memberId, final SubmitFeedbackCommand command) {
        return switch (reception.receiveOrReserve(memberId, command, fingerprint(command))) {
            case Received received -> received.receipt();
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
            throw exception;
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
            throw new RateLimitExceededException(FEEDBACK_REQUEST_LIMIT_EXCEEDED, "이미지 처리 한도 초과", 5L);
        }
        try {
            var images = prepareImages(command.screenshots(), reservation);
            var attachments = images.stream().map(FeedbackImage::attachment).toList();
            // 일부 파일만 저장돼도 정리할 수 있도록 업로드 전에 모든 경로를 기록한다.
            reception.registerAttachments(memberId, command.submissionId(), reservation, attachments);
            for (FeedbackImage image : images) {
                var file = image.attachment();
                storage.upload(file.key(), file.mediaType(), image.bytes());
            }
        } finally {
            imageWorkers.release();
        }
    }

    private List<FeedbackImage> prepareImages(final List<byte[]> screenshots, final Reserved reservation) {
        List<FeedbackImage> images = new ArrayList<>();
        for (int index = 0; index < screenshots.size(); index++) {
            String key = storage.key(reservation.feedbackId(), reservation.attemptNumber(), index + 1);
            images.add(FeedbackImage.sanitize(screenshots.get(index), index, key));
        }
        return images;
    }

    private static byte[] fingerprint(final SubmitFeedbackCommand command) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            append(digest, command.feedback().type().name().getBytes(StandardCharsets.UTF_8));
            append(digest, command.feedback().content().getBytes(StandardCharsets.UTF_8));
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
