package com.jachwisunbae.feedback.service.dto.result;

import java.time.Instant;

public record FeedbackReceipt(long feedbackId, Instant receivedAt, boolean replay) {
}
