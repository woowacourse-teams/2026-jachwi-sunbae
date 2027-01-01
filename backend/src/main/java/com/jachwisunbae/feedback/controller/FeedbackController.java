package com.jachwisunbae.feedback.controller;

import com.jachwisunbae.auth.web.AuthenticatedMemberId;
import com.jachwisunbae.common.web.ApiResponse;
import com.jachwisunbae.feedback.controller.dto.request.FeedbackSubmissionRequest;
import com.jachwisunbae.feedback.controller.dto.response.FeedbackReceiptResponse;
import com.jachwisunbae.feedback.service.FeedbackService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Encoding;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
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
    @Operation(summary = "사용자 의견 접수",
            description = "익명 회원도 의견과 스크린샷을 보낼 수 있습니다. 입력·첨부 오류는 400, 인증 실패는 401, "
                    + "접수 기록을 이용할 수 없으면 404, 요청 제한은 429(Retry-After), 저장 실패는 500을 반환합니다.")
    @RequestBody(required = true, content = @Content(
            mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
            schema = @Schema(implementation = FeedbackSubmissionRequest.class),
            encoding = @Encoding(name = "feedback", contentType = MediaType.APPLICATION_JSON_VALUE)))
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "신규 접수")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "동일 요청의 기존 접수 결과")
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
