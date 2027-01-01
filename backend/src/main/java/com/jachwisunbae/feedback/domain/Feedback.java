package com.jachwisunbae.feedback.domain;

import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_INVALID_INPUT;

import com.jachwisunbae.common.exception.client.InvalidInputException;
import java.util.regex.Pattern;

public record Feedback(FeedbackType type, String content) {

    private static final int MAX_CONTENT_LENGTH = 1_000;
    private static final Pattern EDGE_WHITE_SPACE = Pattern.compile("^\\p{IsWhite_Space}+|\\p{IsWhite_Space}+$");

    public Feedback {
        if (type == null) {
            throw InvalidInputException.forField(FEEDBACK_INVALID_INPUT, "type");
        }
        content = normalizeContent(content);
    }

    private static String normalizeContent(final String content) {
        if (content == null) {
            throw InvalidInputException.forField(FEEDBACK_INVALID_INPUT, "content");
        }
        String normalized = EDGE_WHITE_SPACE.matcher(content.replace("\r\n", "\n").replace('\r', '\n')).replaceAll("");
        if (normalized.isEmpty() || normalized.codePointCount(0, normalized.length()) > MAX_CONTENT_LENGTH
                || normalized.codePoints().anyMatch(value -> value >= 0xD800 && value <= 0xDFFF)) {
            throw InvalidInputException.forField(FEEDBACK_INVALID_INPUT, "content");
        }
        return normalized;
    }
}
