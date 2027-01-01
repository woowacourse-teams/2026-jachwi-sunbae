package com.jachwisunbae.feedback.controller;

import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_INVALID_ATTACHMENT;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_INVALID_INPUT;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_SUBMISSION_FAILED;

import com.fasterxml.jackson.core.JsonParser;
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
import jakarta.servlet.http.Part;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

@Component
public class FeedbackUpload {

    private static final int MAX_IMAGE_BYTES = 5 * 1024 * 1024;
    private static final int MAX_JSON_BYTES = 16 * 1024;
    private final ObjectReader metadataReader;

    public FeedbackUpload(final ObjectMapper objectMapper) {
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

    public FeedbackSubmissionRequest parse(final Collection<Part> parts) {
        Part metadata = null;
        List<Part> screenshots = new ArrayList<>();
        for (Part part : parts) {
            if (part.getName().equals("feedback") && metadata == null) {
                metadata = part;
            } else if (part.getName().equals("screenshots")) {
                screenshots.add(part);
            } else {
                throw inputError("feedback");
            }
        }
        if (metadata == null || metadata.getSize() > MAX_JSON_BYTES || !isJson(metadata.getContentType())) {
            throw inputError("feedback");
        }
        if (screenshots.size() > 3) {
            throw attachmentError("screenshots");
        }
        FeedbackMetadataRequest body = readMetadata(metadata);
        List<byte[]> files = new ArrayList<>();
        for (int index = 0; index < screenshots.size(); index++) {
            files.add(readScreenshot(screenshots.get(index), index));
        }
        return new FeedbackSubmissionRequest(body, files);
    }

    private FeedbackMetadataRequest readMetadata(final Part part) {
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
        } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
            throw inputError("feedback");
        } catch (IOException exception) {
            throw new InternalSystemException(FEEDBACK_SUBMISSION_FAILED, "의견 요청을 읽을 수 없습니다.", exception);
        }
    }

    private byte[] readScreenshot(final Part part, final int index) {
        String field = "screenshots[" + index + "]";
        if (part.getSize() <= 0 || part.getSize() > MAX_IMAGE_BYTES) {
            throw attachmentError(field);
        }
        try (var input = part.getInputStream()) {
            byte[] bytes = input.readNBytes(MAX_IMAGE_BYTES + 1);
            if (bytes.length == 0 || bytes.length > MAX_IMAGE_BYTES) {
                throw attachmentError(field);
            }
            return bytes;
        } catch (IOException exception) {
            throw new InternalSystemException(FEEDBACK_SUBMISSION_FAILED, "의견 요청을 읽을 수 없습니다.", exception);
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
