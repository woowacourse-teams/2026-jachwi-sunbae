package com.jachwisunbae.feedback.controller.dto.response;

import com.jachwisunbae.feedback.domain.FeedbackStatus;
import com.jachwisunbae.feedback.domain.FeedbackType;
import com.jachwisunbae.feedback.repository.FeedbackRepository.Entry;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

public record FeedbackResponse(UUID id, FeedbackType type, String content, FeedbackStatus status,
                               Instant createdAt, Instant updatedAt) {

    public static FeedbackResponse from(final Entry entry) {
        return new FeedbackResponse(entry.id(), entry.type(), entry.content(), entry.status(),
                entry.createdAt().toInstant(ZoneOffset.UTC), entry.updatedAt().toInstant(ZoneOffset.UTC));
    }
}
