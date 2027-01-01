package com.jachwisunbae.feedback.domain;

import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.regex.Pattern;

public record FeedbackSubmission(long id, long memberId, byte[] fingerprint, State state, int lastAttempt,
                                 LocalDateTime receivedAt, LocalDateTime expiresAt) {

    private static final int RETENTION_DAYS = 180;
    private static final int MAX_CONTENT_LENGTH = 1_000;
    private static final Set<String> TYPES = Set.of("BUG", "INCONVENIENCE", "SUGGESTION", "OTHER");
    private static final Pattern EDGE_WHITE_SPACE = Pattern.compile("^\\p{IsWhite_Space}+|\\p{IsWhite_Space}+$");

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

    public static boolean supportsType(final String type) {
        return type != null && TYPES.contains(type);
    }

    public static String normalizeContent(final String content) {
        return EDGE_WHITE_SPACE.matcher(content.replace("\r\n", "\n").replace('\r', '\n')).replaceAll("");
    }

    public static boolean isValidContent(final String content) {
        return !content.isEmpty() && content.codePointCount(0, content.length()) <= MAX_CONTENT_LENGTH
                && content.codePoints().noneMatch(value -> value >= 0xD800 && value <= 0xDFFF);
    }

    public static LocalDateTime expirationFrom(final LocalDateTime receivedAt) {
        return receivedAt.plusDays(RETENTION_DAYS);
    }
}
