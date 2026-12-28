package com.jachwisunbae.feedback.service;

import com.jachwisunbae.common.exception.errorcode.ErrorCode;
import java.util.List;

public class FeedbackException extends RuntimeException {

    private final ErrorCode code;
    private final List<String> fields;
    private final Long retryAfter;

    public FeedbackException(final ErrorCode code) {
        this(code, List.of(), null);
    }

    public FeedbackException(final ErrorCode code, final List<String> fields, final Long retryAfter) {
        super(code.publicMessage());
        this.code = code;
        this.fields = List.copyOf(fields);
        this.retryAfter = retryAfter;
    }

    public ErrorCode code() {
        return code;
    }

    public List<String> fields() {
        return fields;
    }

    public Long retryAfter() {
        return retryAfter;
    }
}
