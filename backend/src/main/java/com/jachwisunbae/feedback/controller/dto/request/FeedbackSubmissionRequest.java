package com.jachwisunbae.feedback.controller.dto.request;

import com.jachwisunbae.feedback.domain.FeedbackAttachment;
import com.jachwisunbae.feedback.service.dto.command.SubmitFeedbackCommand;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

public record FeedbackSubmissionRequest(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) FeedbackMetadataRequest feedback,
        @ArraySchema(maxItems = FeedbackAttachment.MAX_COUNT, schema = @Schema(type = "string", format = "binary",
                description = "JPEG, PNG, WebP 정적 이미지. 장당 최대 5MiB")) List<byte[]> screenshots) {

    public SubmitFeedbackCommand toCommand() {
        return new SubmitFeedbackCommand(feedback.submissionId(), feedback.toDomain(), screenshots);
    }
}
