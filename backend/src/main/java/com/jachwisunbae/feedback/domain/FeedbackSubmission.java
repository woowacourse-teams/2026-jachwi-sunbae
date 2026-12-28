package com.jachwisunbae.feedback.domain;

import java.time.LocalDateTime;

public record FeedbackSubmission(long id, long memberId, byte[] fingerprint, State state, int lastAttempt,
                                 LocalDateTime receivedAt, LocalDateTime expiresAt) {

    public enum State {
        PENDING, RECEIVED, HIDDEN
    }

    public boolean accessibleTo(final long member, final LocalDateTime now) {
        return memberId == member && state != State.HIDDEN && (expiresAt == null || expiresAt.isAfter(now));
    }
}
