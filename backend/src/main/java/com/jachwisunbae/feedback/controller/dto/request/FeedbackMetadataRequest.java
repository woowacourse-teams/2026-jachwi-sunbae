package com.jachwisunbae.feedback.controller.dto.request;

import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_INVALID_INPUT;

import com.jachwisunbae.feedback.domain.FeedbackSubmission;
import com.jachwisunbae.feedback.service.FeedbackException;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.regex.Pattern;

public record FeedbackMetadataRequest(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, format = "uuid",
                description = "소문자 UUID v4. 동일 요청의 재시도에서 재사용") String submissionId,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED,
                allowableValues = {"BUG", "INCONVENIENCE", "SUGGESTION", "OTHER"}) String type,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, minLength = 1, maxLength = 1000,
                description = "앞뒤 공백 제거 후 유니코드 코드 포인트 기준") String content) {

    private static final Pattern UUID_V4 = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");

    public FeedbackMetadataRequest validated() {
        if (submissionId == null || !UUID_V4.matcher(submissionId).matches()) {
            throw invalid("submissionId");
        }
        if (!FeedbackSubmission.supportsType(type)) {
            throw invalid("type");
        }
        if (content == null) {
            throw invalid("content");
        }
        String normalized = FeedbackSubmission.normalizeContent(content);
        if (!FeedbackSubmission.isValidContent(normalized)) {
            throw invalid("content");
        }
        return new FeedbackMetadataRequest(submissionId, type, normalized);
    }

    private static FeedbackException invalid(final String field) {
        return new FeedbackException(FEEDBACK_INVALID_INPUT, List.of(field), null);
    }
}
