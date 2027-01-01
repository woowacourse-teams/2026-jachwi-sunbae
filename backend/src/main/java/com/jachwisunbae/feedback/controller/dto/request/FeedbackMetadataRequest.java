package com.jachwisunbae.feedback.controller.dto.request;

import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_INVALID_INPUT;

import com.jachwisunbae.common.exception.client.InvalidInputException;
import com.jachwisunbae.feedback.domain.Feedback;
import com.jachwisunbae.feedback.domain.FeedbackType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.regex.Pattern;

public record FeedbackMetadataRequest(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, format = "uuid",
                description = "소문자 UUID v4. 동일 요청의 재시도에서 재사용") String submissionId,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, implementation = FeedbackType.class) String type,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, minLength = 1, maxLength = 1000,
                description = "앞뒤 공백 제거 후 유니코드 코드 포인트 기준") String content) {

    private static final Pattern UUID_V4 = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");

    public Feedback toDomain() {
        if (submissionId == null || !UUID_V4.matcher(submissionId).matches()) {
            throw InvalidInputException.forField(FEEDBACK_INVALID_INPUT, "submissionId");
        }
        return new Feedback(FeedbackType.from(type), content);
    }
}
