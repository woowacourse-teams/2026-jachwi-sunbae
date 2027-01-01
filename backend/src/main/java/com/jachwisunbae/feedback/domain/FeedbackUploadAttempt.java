package com.jachwisunbae.feedback.domain;

import java.time.Duration;
import java.time.LocalDateTime;

public record FeedbackUploadAttempt(long id, int number, LocalDateTime leaseUntil) {

    public static final Duration CLEANUP_GRACE = Duration.ofMinutes(10);

    public boolean isActiveAt(final LocalDateTime now) {
        return leaseUntil.isAfter(now);
    }
}
