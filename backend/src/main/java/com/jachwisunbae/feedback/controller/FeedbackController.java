package com.jachwisunbae.feedback.controller;

import com.jachwisunbae.auth.web.AuthenticatedMemberId;
import com.jachwisunbae.common.web.ApiResponse;
import com.jachwisunbae.feedback.controller.dto.request.CreateFeedbackRequest;
import com.jachwisunbae.feedback.controller.dto.response.FeedbackResponse;
import com.jachwisunbae.feedback.domain.Feedback;
import com.jachwisunbae.feedback.service.FeedbackService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/feedbacks")
public class FeedbackController {

    private final FeedbackService service;

    public FeedbackController(final FeedbackService service) {
        this.service = service;
    }

    @PostMapping
    @Operation(summary = "의견 접수")
    public ResponseEntity<ApiResponse<UUID>> submit(@AuthenticatedMemberId final Long memberId,
                                                     @Valid @RequestBody final CreateFeedbackRequest request) {
        var feedback = new Feedback(request.type(), request.content());
        boolean created = service.submit(memberId, request.submissionId(), feedback);
        return ResponseEntity.status(created ? HttpStatus.CREATED : HttpStatus.OK)
                .body(ApiResponse.of(request.submissionId()));
    }

    @GetMapping
    @Operation(summary = "내 의견 목록")
    public ResponseEntity<ApiResponse<List<FeedbackResponse>>> findMine(@AuthenticatedMemberId final Long memberId,
            @Min(0) @RequestParam(defaultValue = "0") final int page) {
        var entries = service.findMine(memberId, page).stream().map(FeedbackResponse::from).toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.of(entries));
    }
}
