package com.jachwisunbae.feedback.domain;

import java.time.Duration;

public record FeedbackAttachment(String mediaType, int size, String key) {

    public static final Duration CLEANUP_DELAY = Duration.ofMinutes(10);
}
