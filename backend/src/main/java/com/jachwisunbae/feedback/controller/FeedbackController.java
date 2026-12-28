package com.jachwisunbae.feedback.controller;

import com.jachwisunbae.auth.web.AuthenticatedMemberId;
import com.jachwisunbae.feedback.service.FeedbackService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Encoding;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@SecurityRequirement(name = "bearerAuth")
public class FeedbackController {

    public static final String PATH = "/api/feedbacks";

    private final FeedbackService service;
    private final FeedbackUpload upload;

    public FeedbackController(final FeedbackService service, final FeedbackUpload upload) {
        this.service = service;
        this.upload = upload;
    }

    @PostMapping(path = PATH, consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "사용자 의견 접수",
            description = "익명 회원을 포함한 인증 회원이 의견과 선택한 스크린샷을 전송합니다.",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
                            schema = @Schema(implementation = SubmissionParts.class),
                            encoding = @Encoding(name = "feedback", contentType = MediaType.APPLICATION_JSON_VALUE))))
    @ApiResponse(responseCode = "201", description = "신규 접수")
    @ApiResponse(responseCode = "200", description = "같은 의견의 접수 결과 반환")
    @ApiResponse(responseCode = "400", description = "입력·첨부 오류, 같은 식별자에 다른 요청 또는 접수 진행 중")
    @ApiResponse(responseCode = "401", description = "회원 인증 필요 또는 만료")
    @ApiResponse(responseCode = "404", description = "접수 결과를 이용할 수 없음")
    @ApiResponse(responseCode = "429", description = "일일 접수 또는 요청 한도 초과")
    @ApiResponse(responseCode = "500", description = "접수 또는 파일 저장 실패")
    public ResponseEntity<com.jachwisunbae.common.web.ApiResponse<ReceiptResponse>> submit(
            @AuthenticatedMemberId final Long memberId, final HttpServletRequest request)
            throws ServletException, IOException {
        var receipt = service.submit(memberId, upload.parse(request.getParts()));
        return ResponseEntity.status(receipt.replay() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(com.jachwisunbae.common.web.ApiResponse.of("의견을 접수했어요.",
                        new ReceiptResponse(receipt.feedbackId(), receipt.receivedAt())));
    }

    public record ReceiptResponse(long feedbackId, Instant receivedAt) {
    }

    private record SubmissionParts(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) SubmissionMetadata feedback,
            @io.swagger.v3.oas.annotations.media.ArraySchema(maxItems = 3,
                    schema = @Schema(type = "string", format = "binary",
                            description = "JPEG, PNG, WebP 정적 이미지. 장당 최대 5MiB"))
            java.util.List<String> screenshots) {
    }

    private record SubmissionMetadata(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, format = "uuid",
                    description = "소문자 UUID v4. 동일 요청의 재시도에서 재사용") String submissionId,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED,
                    allowableValues = {"BUG", "INCONVENIENCE", "SUGGESTION", "OTHER"}) String type,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, minLength = 1, maxLength = 1000) String content) {
    }
}
