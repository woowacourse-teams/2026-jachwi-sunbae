package com.jachwisunbae.feedback.controller;

import com.jachwisunbae.common.web.ApiResponse;
import com.jachwisunbae.feedback.controller.dto.response.FeedbackResponse;
import com.jachwisunbae.feedback.domain.FeedbackStatus;
import com.jachwisunbae.feedback.service.FeedbackService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/feedbacks")
public class AdminFeedbackController {

    private final FeedbackService service;

    public AdminFeedbackController(final FeedbackService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "운영자 의견 목록")
    public ResponseEntity<ApiResponse<List<FeedbackResponse>>> findAll(
            @Min(0) @RequestParam(defaultValue = "0") final int page) {
        var entries = service.findAll(page).stream().map(FeedbackResponse::from).toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.of(entries));
    }

    @GetMapping("/{id}")
    @Operation(summary = "운영자 의견 단건 조회")
    public ResponseEntity<ApiResponse<FeedbackResponse>> findById(@PathVariable final UUID id) {
        var feedback = FeedbackResponse.from(service.findById(id));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.of(feedback));
    }

    @PatchMapping("/{id}/status")
    @Operation(summary = "의견 처리 상태 수정")
    public ResponseEntity<Void> updateStatus(@PathVariable final UUID id,
                                             @Valid @RequestBody final StatusRequest request) {
        service.updateStatus(id, request.status());
        return ResponseEntity.noContent().build();
    }

    public record StatusRequest(@NotNull FeedbackStatus status) {
    }
}
