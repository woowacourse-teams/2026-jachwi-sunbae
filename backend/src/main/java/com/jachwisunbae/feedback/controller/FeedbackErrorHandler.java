package com.jachwisunbae.feedback.controller;

import com.jachwisunbae.common.exception.errorcode.ErrorCode;
import com.jachwisunbae.common.web.error.ErrorResponse;
import com.jachwisunbae.common.web.error.FieldErrorResponse;
import com.jachwisunbae.feedback.service.FeedbackException;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Order(0)
@RestControllerAdvice(assignableTypes = FeedbackController.class)
class FeedbackErrorHandler {

    @ExceptionHandler(FeedbackException.class)
    public ResponseEntity<ErrorResponse> handleFeedback(final FeedbackException exception) {
        ErrorCode code = exception.code();
        HttpStatus status = switch (code) {
            case ACCESS_TOKEN_INVALID -> HttpStatus.UNAUTHORIZED;
            case FEEDBACK_NOT_AVAILABLE -> HttpStatus.NOT_FOUND;
            case FEEDBACK_DAILY_LIMIT_EXCEEDED, FEEDBACK_REQUEST_LIMIT_EXCEEDED -> HttpStatus.TOO_MANY_REQUESTS;
            case FEEDBACK_SUBMISSION_FAILED -> HttpStatus.INTERNAL_SERVER_ERROR;
            default -> HttpStatus.BAD_REQUEST;
        };
        var builder = ResponseEntity.status(status);
        if (exception.retryAfter() != null) {
            builder.header(HttpHeaders.RETRY_AFTER, Long.toString(exception.retryAfter()));
        }
        var fields = exception.fields().stream()
                .map(field -> new FieldErrorResponse(field, code.publicMessage()))
                .toList();
        return builder.body(new ErrorResponse(code.name(), code.publicMessage(), fields));
    }
}
