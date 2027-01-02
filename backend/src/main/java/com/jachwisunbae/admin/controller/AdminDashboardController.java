package com.jachwisunbae.admin.controller;

import com.jachwisunbae.admin.service.AdminDashboardService;
import com.jachwisunbae.admin.service.AdminDashboardService.Snapshot;
import com.jachwisunbae.admin.service.AdminTrafficService;
import com.jachwisunbae.admin.service.AdminTrafficService.Traffic;
import com.jachwisunbae.common.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/dashboard")
public class AdminDashboardController {

    private final AdminDashboardService dashboard;

    private final AdminTrafficService traffic;

    public AdminDashboardController(AdminDashboardService dashboard, AdminTrafficService traffic) {
        this.dashboard = dashboard;
        this.traffic = traffic;
    }

    @GetMapping
    @Operation(summary = "관리자 DB 대시보드",
            description = "관리자 세션 필요. DB 스냅샷과 완료된 7·30·90일 KST 생성 추이, 접수·미처리 의견을 반환합니다.")
    public ApiResponse<Snapshot> dashboard(@RequestParam(defaultValue = "30") int days) {
        return ApiResponse.of(dashboard.load(days));
    }

    @GetMapping("/traffic")
    @Operation(summary = "관리자 PostHog 기간 지표",
            description = "관리자 세션 필요. 운영 방문·전환·동네 탐색의 고유 사용자 수를 반환합니다. 수집 미확인 여부와 조회 실패를 구분합니다.")
    public ApiResponse<Traffic> traffic(@RequestParam(defaultValue = "30") int days) {
        return ApiResponse.of(traffic.load(days));
    }
}
