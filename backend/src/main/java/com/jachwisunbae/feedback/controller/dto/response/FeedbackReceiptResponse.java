package com.jachwisunbae.feedback.controller.dto.response;

import com.jachwisunbae.feedback.service.dto.result.FeedbackReceipt;
import java.time.Instant;

public record FeedbackReceiptResponse(long feedbackId, Instant receivedAt) {

    public static FeedbackReceiptResponse from(final FeedbackReceipt receipt) {
        return new FeedbackReceiptResponse(receipt.feedbackId(), receipt.receivedAt());
    }
}
