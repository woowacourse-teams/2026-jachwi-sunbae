package com.jachwisunbae.feedback.domain;

import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_NOT_AVAILABLE;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_SUBMISSION_IN_PROGRESS;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_SUBMISSION_MISMATCH;

import com.jachwisunbae.common.exception.client.BusinessRuleViolationException;
import com.jachwisunbae.common.exception.client.ResourceNotFoundException;
import java.security.MessageDigest;
import java.time.LocalDateTime;

public record FeedbackSubmission(long id, long memberId, byte[] fingerprint, FeedbackStatus status,
                                 int uploadNo, LocalDateTime uploadUntil, LocalDateTime receivedAt,
                                 LocalDateTime expiresAt) {

    public void validateRetry(final long requester, final byte[] requestFingerprint, final LocalDateTime now) {
        if (memberId != requester || status == FeedbackStatus.HIDDEN || (expiresAt != null && !expiresAt.isAfter(now))) {
            throw new ResourceNotFoundException(FEEDBACK_NOT_AVAILABLE, "접수 가능한 의견을 찾을 수 없습니다.");
        }
        if (!MessageDigest.isEqual(fingerprint, requestFingerprint)) {
            throw new BusinessRuleViolationException(FEEDBACK_SUBMISSION_MISMATCH, "제출 식별자에 해당하는 요청이 일치하지 않습니다.");
        }
        if (uploadUntil != null && uploadUntil.isAfter(now)) {
            throw new BusinessRuleViolationException(FEEDBACK_SUBMISSION_IN_PROGRESS, "같은 의견을 이미 접수 중입니다.");
        }
    }
}
