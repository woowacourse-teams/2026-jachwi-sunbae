package com.jachwisunbae.feedback.controller.dto.request;

import com.jachwisunbae.feedback.domain.FeedbackType;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record CreateFeedbackRequest(@NotNull UUID submissionId, @NotNull FeedbackType type, @NotNull String content) {
}
