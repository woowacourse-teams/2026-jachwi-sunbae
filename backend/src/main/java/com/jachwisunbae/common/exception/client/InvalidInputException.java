package com.jachwisunbae.common.exception.client;

import com.jachwisunbae.common.exception.errorcode.ErrorCode;

// 사용자가 보낸 값이 허용하는 형식이나 범위를 만족하지 않는다. (400)
public class InvalidInputException extends ClientException {

    private final String field;

    public InvalidInputException(ErrorCode errorCode, String debugMessage) {
        this(errorCode, debugMessage, null);
    }

    public InvalidInputException(ErrorCode errorCode, String debugMessage, Throwable cause) {
        super(errorCode, debugMessage, cause);
        this.field = null;
    }

    private InvalidInputException(String field, ErrorCode errorCode) {
        super(errorCode, "입력 항목이 올바르지 않습니다. " + field);
        this.field = field;
    }

    public static InvalidInputException forField(ErrorCode errorCode, String field) {
        return new InvalidInputException(field, errorCode);
    }

    public String getField() {
        return field;
    }
}
