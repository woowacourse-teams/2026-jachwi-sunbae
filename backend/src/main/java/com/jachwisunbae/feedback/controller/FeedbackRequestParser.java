package com.jachwisunbae.feedback.controller;

import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_INVALID_ATTACHMENT;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_INVALID_INPUT;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_SUBMISSION_FAILED;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.jachwisunbae.common.exception.client.InvalidInputException;
import com.jachwisunbae.common.exception.server.InternalSystemException;
import com.jachwisunbae.feedback.controller.dto.request.FeedbackMetadataRequest;
import com.jachwisunbae.feedback.controller.dto.request.FeedbackSubmissionRequest;
import com.jachwisunbae.feedback.domain.FeedbackAttachment;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.Part;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

@Component
public class FeedbackRequestParser {

    private static final int MAX_JSON_BYTES = 16 * 1024;
    private final ObjectReader metadataReader;

    public FeedbackRequestParser(final ObjectMapper objectMapper) {
        ObjectMapper strictMapper = objectMapper.copy();
        strictMapper.coercionConfigFor(String.class)
                .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
        this.metadataReader = strictMapper.readerFor(FeedbackMetadataRequest.class)
                .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    public FeedbackSubmissionRequest parse(final HttpServletRequest request) {
        try {
            return parseParts(request.getParts());
        } catch (ServletException exception) {
            throw inputError("feedback");
        } catch (IOException exception) {
            throw new InternalSystemException(FEEDBACK_SUBMISSION_FAILED, "의견 요청을 읽을 수 없습니다.", exception);
        }
    }

    private FeedbackSubmissionRequest parseParts(final Collection<Part> parts) throws IOException {
        FeedbackMetadataRequest metadata = null;
        List<byte[]> screenshots = new ArrayList<>();
        for (Part part : parts) {
            if ("screenshots".equals(part.getName())) {
                screenshots.add(readScreenshot(part, screenshots.size()));
                continue;
            }
            if (!"feedback".equals(part.getName()) || metadata != null) {
                throw inputError("feedback");
            }
            metadata = readMetadata(part);
        }
        if (metadata == null) {
            throw inputError("feedback");
        }
        return new FeedbackSubmissionRequest(metadata, screenshots);
    }

    private FeedbackMetadataRequest readMetadata(final Part part) throws IOException {
        if (part.getSize() > MAX_JSON_BYTES || !isJson(part.getContentType())) {
            throw inputError("feedback");
        }
        try (var input = part.getInputStream()) {
            byte[] bytes = input.readNBytes(MAX_JSON_BYTES + 1);
            if (bytes.length > MAX_JSON_BYTES) {
                throw inputError("feedback");
            }
            FeedbackMetadataRequest result = metadataReader.readValue(bytes);
            if (result == null) {
                throw inputError("feedback");
            }
            return result;
        } catch (JsonMappingException exception) {
            String field = exception.getPath().stream()
                    .map(JsonMappingException.Reference::getFieldName)
                    .filter(name -> "submissionId".equals(name) || "type".equals(name) || "content".equals(name))
                    .findFirst().orElse("feedback");
            throw inputError(field);
        } catch (JsonProcessingException exception) {
            throw inputError("feedback");
        }
    }

    private byte[] readScreenshot(final Part part, final int index) throws IOException {
        if (index >= FeedbackAttachment.MAX_COUNT) {
            throw attachmentError("screenshots");
        }
        String field = "screenshots[" + index + "]";
        if (part.getSize() <= 0 || part.getSize() > FeedbackAttachment.MAX_BYTES) {
            throw attachmentError(field);
        }
        try (var input = part.getInputStream()) {
            byte[] bytes = input.readNBytes(FeedbackAttachment.MAX_BYTES + 1);
            if (bytes.length == 0 || bytes.length > FeedbackAttachment.MAX_BYTES) {
                throw attachmentError(field);
            }
            return bytes;
        }
    }

    private static boolean isJson(final String type) {
        if (type == null) {
            return false;
        }
        try {
            return MediaType.APPLICATION_JSON.includes(MediaType.parseMediaType(type));
        } catch (InvalidMediaTypeException exception) {
            return false;
        }
    }

    private static InvalidInputException inputError(final String field) {
        return InvalidInputException.forField(FEEDBACK_INVALID_INPUT, field);
    }

    private static InvalidInputException attachmentError(final String field) {
        return InvalidInputException.forField(FEEDBACK_INVALID_ATTACHMENT, field);
    }
}
