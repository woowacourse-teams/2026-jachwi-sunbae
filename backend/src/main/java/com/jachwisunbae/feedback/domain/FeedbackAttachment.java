package com.jachwisunbae.feedback.domain;

import java.time.Duration;

public record FeedbackAttachment(String mediaType, int size, String key) {

    public static final int MAX_COUNT = 3;
    public static final int MAX_BYTES = 5 * 1024 * 1024;
    public static final Duration CLEANUP_DELAY = Duration.ofMinutes(10);
}
