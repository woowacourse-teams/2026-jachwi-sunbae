package com.jachwisunbae.feedback.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jachwisunbae.common.exception.client.InvalidInputException;
import com.jachwisunbae.common.exception.errorcode.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class FeedbackTest {

    @Test
    @DisplayName("의견은 앞뒤 공백과 줄바꿈을 정리하고 유니코드 코드 포인트 기준으로 1,000자까지 허용한다")
    void normalizesContentBeforeCountingCodePoints() {
        String body = "📝".repeat(998) + "\n끝";
        Feedback feedback = new Feedback(FeedbackType.BUG, "\u00a0" + body.replace("\n", "\r\n") + " ");
        assertThat(feedback.content()).isEqualTo(body);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" \t\n", "\u00a0", "\uD800"})
    @DisplayName("비어 있거나 올바르지 않은 유니코드 본문을 거절한다")
    void rejectsInvalidContent(String content) {
        assertThatThrownBy(() -> new Feedback(FeedbackType.OTHER, content))
                .isInstanceOfSatisfying(InvalidInputException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(ErrorCode.FEEDBACK_INVALID_INPUT);
                    assertThat(error.getField()).isEqualTo("content");
                });
    }

    @Test
    @DisplayName("1,001자 본문은 거절한다")
    void rejectsLongContent() {
        assertThatThrownBy(() -> new Feedback(FeedbackType.BUG, "가".repeat(1_001)))
                .isInstanceOfSatisfying(InvalidInputException.class, error ->
                        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.FEEDBACK_INVALID_INPUT));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"bug", "UNKNOWN"})
    @DisplayName("지원하지 않는 유형을 거절한다")
    void rejectsUnsupportedType(String type) {
        assertThatThrownBy(() -> FeedbackType.from(type))
                .isInstanceOfSatisfying(InvalidInputException.class, error -> {
                    assertThat(error.getErrorCode()).isEqualTo(ErrorCode.FEEDBACK_INVALID_INPUT);
                    assertThat(error.getField()).isEqualTo("type");
                });
    }
}
