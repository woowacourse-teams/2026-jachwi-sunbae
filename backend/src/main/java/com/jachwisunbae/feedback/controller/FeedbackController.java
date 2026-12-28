package com.jachwisunbae.feedback.controller;

import com.jachwisunbae.auth.web.AuthenticatedMemberId;
import com.jachwisunbae.common.web.ApiResponse;
import com.jachwisunbae.feedback.controller.dto.response.FeedbackReceiptResponse;
import com.jachwisunbae.feedback.service.FeedbackService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@SecurityRequirement(name = "bearerAuth")
public class FeedbackController implements FeedbackSubmissionApi {

    public static final String PATH = "/api/feedbacks";

    private final FeedbackService service;
    private final FeedbackUpload upload;

    public FeedbackController(final FeedbackService service, final FeedbackUpload upload) {
        this.service = service;
        this.upload = upload;
    }

    @Override
    @PostMapping(path = PATH, consumes = MediaType.MULTIPART_FORM_DATA_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ApiResponse<FeedbackReceiptResponse>> submit(
            @AuthenticatedMemberId final Long memberId, final HttpServletRequest request)
            throws ServletException, IOException {
        var receipt = service.submit(memberId, upload.parse(request.getParts()).toCommand());
        return ResponseEntity.status(receipt.replay() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(ApiResponse.of("의견을 접수했어요.", FeedbackReceiptResponse.from(receipt)));
    }
}
