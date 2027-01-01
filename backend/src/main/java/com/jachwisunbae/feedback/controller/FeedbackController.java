package com.jachwisunbae.feedback.controller;

import com.jachwisunbae.auth.web.AuthenticatedMemberId;
import com.jachwisunbae.common.web.ApiResponse;
import com.jachwisunbae.feedback.controller.dto.response.FeedbackReceiptResponse;
import com.jachwisunbae.feedback.service.FeedbackService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/feedbacks")
@Tag(name = "Feedback", description = "사용자 의견 접수 API")
@SecurityRequirement(name = "bearerAuth")
public class FeedbackController {

    private final FeedbackService service;
    private final FeedbackUpload upload;

    public FeedbackController(final FeedbackService service, final FeedbackUpload upload) {
        this.service = service;
        this.upload = upload;
    }

    @PostMapping(
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    @FeedbackSubmissionDocs
    public ResponseEntity<ApiResponse<FeedbackReceiptResponse>> submit(
            @AuthenticatedMemberId final Long memberId,
            final HttpServletRequest request)
            throws ServletException, IOException {
        var command = upload.parse(request.getParts()).toCommand();
        var receipt = service.submit(memberId, command);
        HttpStatus status = receipt.replay() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status)
                .body(ApiResponse.of("의견을 접수했어요.", FeedbackReceiptResponse.from(receipt)));
    }
}
