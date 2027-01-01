package com.jachwisunbae.admin.controller;

import static com.jachwisunbae.admin.web.AdminAuthenticationFilter.PRINCIPAL;
import static com.jachwisunbae.feedback.service.AdminFeedbackService.PAGE_SIZE;

import com.jachwisunbae.admin.auth.AdminSessions.Principal;
import com.jachwisunbae.common.exception.client.AuthenticationFailedException;
import com.jachwisunbae.common.exception.errorcode.ErrorCode;
import com.jachwisunbae.common.web.ApiResponse;
import com.jachwisunbae.feedback.controller.dto.response.FeedbackResponse;
import com.jachwisunbae.feedback.domain.FeedbackStatus;
import com.jachwisunbae.feedback.domain.FeedbackType;
import com.jachwisunbae.feedback.repository.AdminFeedbackRepository.Review;
import com.jachwisunbae.feedback.service.AdminFeedbackService;
import com.jachwisunbae.feedback.service.AdminFeedbackService.Change;
import com.jachwisunbae.feedback.service.AdminFeedbackService.Filter;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.ResponseEntity;

@RestController
@RequestMapping("/api/admin/feedbacks")
public class AdminFeedbackController {

    private final AdminFeedbackService service;

    public AdminFeedbackController(AdminFeedbackService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "운영자 의견 목록",
            description = "관리자 세션 필요. 최신순 10건씩 조회합니다. 날짜는 KST 달력 기준이고 끝 날짜는 포함합니다. 400 입력 오류, 401 미인증.")
    public ApiResponse<PageResponse> list(@Valid @ParameterObject @ModelAttribute ListFilter filter) {
        return find(filter, "");
    }

    @PostMapping("/search")
    @Operation(summary = "운영자 의견 본문 검색",
            description = "관리자 세션과 허용 Origin이 필요합니다. 분류·상태·날짜·페이지는 목록과 동일합니다. 검색어는 URL 로그 노출을 방지하기 위해 본문으로 받습니다.")
    public ApiResponse<PageResponse> search(@Valid @ParameterObject @ModelAttribute ListFilter filter,
                                            @Valid @RequestBody SearchRequest request) {
        return find(filter, request.query());
    }

    private ApiResponse<PageResponse> find(ListFilter filter, String query) {
        int page = filter.page() == null ? 0 : filter.page();
        var visible = service.list(new Filter(filter.type(), filter.status(), Boolean.TRUE.equals(filter.pending()),
                filter.from(), filter.to(), query, page));
        return ApiResponse.of(new PageResponse(visible.items().stream().map(FeedbackResponse::from).toList(),
                visible.total(), page, PAGE_SIZE));
    }

    @GetMapping("/{feedbackId}")
    @Operation(summary = "운영자 의견 단건 조회",
            description = "관리자 세션 필요. 텍스트 본문, 현재 내부 메모, 버전 및 최근 처리 이력 최대 100건을 반환합니다. 401 미인증, 404 접근 종료 또는 없음.")
    public ApiResponse<DetailResponse> detail(@PathVariable UUID feedbackId) {
        var detail = service.detail(feedbackId);
        return ApiResponse.of(new DetailResponse(FeedbackResponse.from(detail.item().entry()), detail.item().note(),
                detail.item().version(), detail.reviews().stream().map(ReviewResponse::from).toList(),
                detail.historyTruncated()));
    }

    @PatchMapping("/{feedbackId}")
    @Operation(summary = "의견 상태와 내부 메모 저장",
            description = "관리자 세션과 허용 Origin 필요. 버전 불일치 또는 허용되지 않은 전이는 400, 세션 없음은 401, 출처 불일치는 403, 조회 불가는 404입니다.")
    public ResponseEntity<Void> review(@PathVariable UUID feedbackId, @RequestAttribute(PRINCIPAL) Principal actor,
                                       @Valid @RequestBody ReviewRequest request) {
        if (request.expectedAdminId() != null && !actor.adminId().equals(request.expectedAdminId())) {
            throw new AuthenticationFailedException(ErrorCode.ADMIN_ACCESS_DENIED, "화면의 관리자와 세션이 다름");
        }
        service.review(feedbackId, actor.adminId(), new Change(request.version(), request.status(), request.note()));
        return ResponseEntity.noContent().build();
    }

    public record ListFilter(FeedbackType type, FeedbackStatus status, Boolean pending,
                             @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                             @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                             @Min(0) @Max(10000) Integer page) {
    }

    public record SearchRequest(@NotBlank @Size(max = 100) String query) {
    }

    public record ReviewRequest(@NotNull @Min(0) Long version, @NotNull FeedbackStatus status,
                                @NotNull @Size(max = 1000) String note, @Size(max = 48) String expectedAdminId) {
    }

    public record PageResponse(List<FeedbackResponse> items, long total, int page, int size) {
    }

    public record DetailResponse(FeedbackResponse feedback, String note, long version, List<ReviewResponse> history,
                                 boolean historyTruncated) {
    }

    public record ReviewResponse(String adminId, FeedbackStatus previousStatus, FeedbackStatus nextStatus,
                                 boolean noteChanged, Instant changedAt) {

        static ReviewResponse from(Review review) {
            return new ReviewResponse(review.adminId(), review.previousStatus(), review.nextStatus(),
                    review.noteChanged(), review.changedAt().toInstant(ZoneOffset.UTC));
        }
    }
}
