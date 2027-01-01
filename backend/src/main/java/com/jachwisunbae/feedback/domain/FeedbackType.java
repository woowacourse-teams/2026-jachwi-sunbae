package com.jachwisunbae.feedback.domain;

import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_INVALID_INPUT;

import com.jachwisunbae.common.exception.client.InvalidInputException;

public enum FeedbackType {
    BUG, INCONVENIENCE, SUGGESTION, OTHER;

    public static FeedbackType from(final String value) {
        for (FeedbackType type : values()) {
            if (type.name().equals(value)) {
                return type;
            }
        }
        throw InvalidInputException.forField(FEEDBACK_INVALID_INPUT, "type");
    }
}
