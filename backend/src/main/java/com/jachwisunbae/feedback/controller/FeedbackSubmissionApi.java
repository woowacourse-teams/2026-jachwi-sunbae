package com.jachwisunbae.feedback.controller;

import com.jachwisunbae.common.web.error.ErrorResponse;
import com.jachwisunbae.feedback.controller.dto.request.FeedbackSubmissionRequest;
import com.jachwisunbae.feedback.controller.dto.response.FeedbackReceiptResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Encoding;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

interface FeedbackSubmissionApi {

    @Operation(summary = "사용자 의견 접수",
            description = "익명 회원을 포함한 인증 회원이 의견과 선택한 스크린샷을 전송합니다.",
            requestBody = @RequestBody(required = true,
                    content = @Content(mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
                            schema = @Schema(implementation = FeedbackSubmissionRequest.class),
                            encoding = @Encoding(name = "feedback", contentType = MediaType.APPLICATION_JSON_VALUE))))
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "신규 접수"),
            @ApiResponse(responseCode = "200", description = "같은 의견의 접수 결과 반환"),
            @ApiResponse(responseCode = "400",
                    description = "입력·첨부 오류, 같은 식별자에 다른 요청 또는 접수 진행 중",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "401",
                    description = "회원 인증 필요 또는 만료",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "404",
                    description = "접수 결과를 이용할 수 없음",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "429",
                    description = "일일 접수 또는 요청 한도 초과",
                    headers = @Header(name = HttpHeaders.RETRY_AFTER, schema = @Schema(type = "integer")),
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "500",
                    description = "접수 또는 파일 저장 실패",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = ErrorResponse.class)))
    })
    ResponseEntity<com.jachwisunbae.common.web.ApiResponse<FeedbackReceiptResponse>> submit(Long memberId, HttpServletRequest request)
            throws ServletException, IOException;
}
