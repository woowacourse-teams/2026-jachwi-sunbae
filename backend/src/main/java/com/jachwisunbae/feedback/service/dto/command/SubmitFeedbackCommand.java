package com.jachwisunbae.feedback.service.dto.command;

import com.jachwisunbae.feedback.domain.Feedback;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;

public record SubmitFeedbackCommand(String submissionId, Feedback feedback, List<byte[]> screenshots) {

    public byte[] fingerprint() {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            append(digest, feedback.type().name().getBytes(StandardCharsets.UTF_8));
            append(digest, feedback.content().getBytes(StandardCharsets.UTF_8));
            screenshots.forEach(file -> append(digest, file));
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
