package com.jachwisunbae.feedback.domain;

import java.time.LocalDateTime;

public record FeedbackUploadAttempt(long id, int number, LocalDateTime leaseUntil) {

    public boolean isActiveAt(final LocalDateTime now) {
        return leaseUntil.isAfter(now);
    }
}
