package com.jachwisunbae.feedback.controller;

import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_INVALID_ATTACHMENT;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_INVALID_INPUT;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_SUBMISSION_FAILED;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jachwisunbae.feedback.service.FeedbackException;
import com.jachwisunbae.feedback.service.FeedbackService.Command;
import jakarta.servlet.http.Part;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

@Component
public class FeedbackUpload {

    private static final int MAX_IMAGE_BYTES = 5 * 1024 * 1024;
    private static final int MAX_JSON_BYTES = 16 * 1024;
    private static final Pattern UUID_V4 = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");
    private static final Pattern EDGE_WHITE_SPACE = Pattern.compile("^\\p{IsWhite_Space}+|\\p{IsWhite_Space}+$");
    private static final Set<String> TYPES = Set.of("BUG", "INCONVENIENCE", "SUGGESTION", "OTHER");

    private final ObjectMapper objectMapper;

    public FeedbackUpload(final ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public Command parse(final Collection<Part> parts) {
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
        JsonNode body = readMetadata(metadata);
        String submissionId = text(body, "submissionId");
        String type = text(body, "type");
        String content = EDGE_WHITE_SPACE.matcher(text(body, "content").replace("\r\n", "\n")
                .replace('\r', '\n')).replaceAll("");
        if (!UUID_V4.matcher(submissionId).matches()) {
            throw inputError("submissionId");
        }
        if (!TYPES.contains(type)) {
            throw inputError("type");
        }
        if (content.isEmpty() || content.codePointCount(0, content.length()) > 1000
                || content.codePoints().anyMatch(value -> value >= 0xD800 && value <= 0xDFFF)) {
            throw inputError("content");
        }
        List<byte[]> files = new ArrayList<>();
        for (int index = 0; index < screenshots.size(); index++) {
            files.add(readScreenshot(screenshots.get(index), index));
        }
        return new Command(submissionId, type, content, files);
    }

    private JsonNode readMetadata(final Part part) {
        try (var input = part.getInputStream()) {
            byte[] bytes = input.readNBytes(MAX_JSON_BYTES + 1);
            if (bytes.length > MAX_JSON_BYTES) {
                throw inputError("feedback");
            }
            JsonNode result = objectMapper.reader()
                    .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readTree(bytes);
            if (result == null || !result.isObject()) {
                throw inputError("feedback");
            }
            return result;
        } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
            throw inputError("feedback");
        } catch (IOException exception) {
            throw new FeedbackException(FEEDBACK_SUBMISSION_FAILED);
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
            throw new FeedbackException(FEEDBACK_SUBMISSION_FAILED);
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

    private static String text(final JsonNode body, final String field) {
        JsonNode value = body.path(field);
        if (!value.isTextual()) {
            throw inputError(field);
        }
        return value.textValue();
    }

    private static FeedbackException inputError(final String field) {
        return new FeedbackException(FEEDBACK_INVALID_INPUT, List.of(field), null);
    }

    private static FeedbackException attachmentError(final String field) {
        return new FeedbackException(FEEDBACK_INVALID_ATTACHMENT, List.of(field), null);
    }
}
