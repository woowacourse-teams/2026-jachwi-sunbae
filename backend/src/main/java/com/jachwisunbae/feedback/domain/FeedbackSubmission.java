package com.jachwisunbae.feedback.domain;

import java.security.MessageDigest;
import java.time.LocalDateTime;

public record FeedbackSubmission(long id, long memberId, byte[] fingerprint, State state, int lastAttempt,
                                 LocalDateTime receivedAt, LocalDateTime expiresAt) {

    private static final int RETENTION_DAYS = 180;

    public enum State {
        PENDING, RECEIVED, HIDDEN
    }

    public boolean accessibleTo(final long member, final LocalDateTime now) {
        return memberId == member && state != State.HIDDEN && (expiresAt == null || expiresAt.isAfter(now));
    }

    public boolean matchesFingerprint(final byte[] requestFingerprint) {
        return MessageDigest.isEqual(fingerprint, requestFingerprint);
    }

    public boolean isReceived() {
        return state == State.RECEIVED;
    }

    public boolean isPendingFor(final long member) {
        return memberId == member && state == State.PENDING;
    }

    public static LocalDateTime expirationFrom(final LocalDateTime receivedAt) {
        return receivedAt.plusDays(RETENTION_DAYS);
    }
}
