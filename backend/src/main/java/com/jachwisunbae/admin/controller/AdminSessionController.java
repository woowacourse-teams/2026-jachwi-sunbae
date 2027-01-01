package com.jachwisunbae.admin.controller;

import static com.jachwisunbae.admin.web.AdminAuthenticationFilter.COOKIE;
import static com.jachwisunbae.admin.web.AdminAuthenticationFilter.CURRENT_SESSION;
import static com.jachwisunbae.admin.web.AdminAuthenticationFilter.PRINCIPAL;
import static com.jachwisunbae.admin.web.AdminAuthenticationFilter.SESSIONS;

import com.jachwisunbae.admin.auth.AdminLoginAttempts;
import com.jachwisunbae.admin.auth.AdminSessions;
import com.jachwisunbae.admin.auth.AdminSessions.Principal;
import com.jachwisunbae.admin.web.AdminAuthenticationFilter;
import com.jachwisunbae.common.exception.client.RateLimitExceededException;
import com.jachwisunbae.common.web.ApiResponse;
import com.jachwisunbae.common.web.error.ErrorResponse;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AdminSessionController {

    private final AdminSessions sessions;
    private final boolean secureCookie;

    public AdminSessionController(AdminSessions sessions, @Value("${ADMIN_SESSION_COOKIE_SECURE:true}") boolean secureCookie) {
        this.sessions = sessions;
        this.secureCookie = secureCookie;
    }

    @PostMapping(SESSIONS)
    @Operation(summary = "개인 관리자 세션 발급", description = "허용 Origin과 개인 코드가 필요합니다. 401 인증 실패, 403 출처 거절, 429 시도 제한.")
    public ResponseEntity<ApiResponse<Principal>> create(HttpServletRequest request, @Valid @RequestBody LoginRequest login) {
        var session = sessions.login(login.adminId(), login.code());
        sessions.revoke(AdminAuthenticationFilter.token(request));
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(HttpHeaders.SET_COOKIE, cookie(session.token(), AdminSessions.LIFETIME))
                .body(ApiResponse.of(session.principal()));
    }

    @GetMapping(CURRENT_SESSION)
    @Operation(summary = "현재 관리자 세션 확인", description = "관리자 쿠키 인증이 필요합니다. 만료·회수된 세션은 401입니다.")
    public ApiResponse<Principal> current(@RequestAttribute(PRINCIPAL) Principal principal) {
        return ApiResponse.of(principal);
    }

    @DeleteMapping(CURRENT_SESSION)
    @Operation(summary = "현재 관리자 세션 종료", description = "허용 Origin에서 세션을 회수하고 쿠키를 만료시킵니다. 재호출해도 204를 반환합니다.")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        sessions.revoke(AdminAuthenticationFilter.token(request));
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO)).build();
    }

    @ExceptionHandler(RateLimitExceededException.class)
    public ResponseEntity<ErrorResponse> limited(RateLimitExceededException failure) {
        var code = failure.getErrorCode();
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, Long.toString(AdminLoginAttempts.WINDOW.toSeconds()))
                .body(new ErrorResponse(code.name(), code.publicMessage()));
    }

    private String cookie(String value, Duration age) {
        return ResponseCookie.from(COOKIE, value).path("/api/admin")
                .httpOnly(true).secure(secureCookie).sameSite("Strict").maxAge(age).build().toString();
    }

    public record LoginRequest(
            @NotNull @Pattern(regexp = "[a-z0-9][a-z0-9_-]{1,47}") String adminId,
            @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{16,64}") String code
    ) {
    }
}
