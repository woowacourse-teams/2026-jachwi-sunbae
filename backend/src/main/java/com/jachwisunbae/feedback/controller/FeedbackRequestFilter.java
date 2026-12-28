package com.jachwisunbae.feedback.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.jachwisunbae.common.exception.errorcode.ErrorCode;
import com.jachwisunbae.common.web.ApiRequestPath;
import com.jachwisunbae.common.web.error.ErrorResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.Semaphore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.LOWEST_PRECEDENCE - 10)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class FeedbackRequestFilter extends OncePerRequestFilter {

    private static final Duration WINDOW = Duration.ofMinutes(1);
    private static final int ALLOWED_PER_WINDOW = 60;

    private final Cache<String, Window> windows = Caffeine.newBuilder()
            .maximumSize(10_000)
            .expireAfterWrite(WINDOW)
            .build();
    private final Semaphore requests = new Semaphore(4);
    private final ObjectMapper objectMapper;

    FeedbackRequestFilter(final ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    private record Window(long started, int count) {
    }

    @Override
    protected boolean shouldNotFilter(final HttpServletRequest request) {
        return !"POST".equals(request.getMethod())
                || !FeedbackController.PATH.equals(ApiRequestPath.resolve(request));
    }

    @Override
    protected void doFilterInternal(final HttpServletRequest request, final HttpServletResponse response,
                                    final FilterChain chain) throws ServletException, IOException {
        long now = System.nanoTime();
        Window window = windows.asMap().compute(clientAddress(request), (key, previous) -> {
            if (previous == null || now - previous.started() >= WINDOW.toNanos()) {
                return new Window(now, 1);
            }
            return new Window(previous.started(), Math.min(ALLOWED_PER_WINDOW + 1, previous.count() + 1));
        });
        if (window.count() > ALLOWED_PER_WINDOW) {
            reject(response, Math.max(1, Duration.ofNanos(WINDOW.toNanos() - (now - window.started())).toSeconds() + 1));
            return;
        }
        if (!requests.tryAcquire()) {
            reject(response, 5);
            return;
        }
        try {
            chain.doFilter(request, response);
        } finally {
            requests.release();
        }
    }

    private static String clientAddress(final HttpServletRequest request) {
        String peer = request.getRemoteAddr();
        String forwarded = request.getHeader("X-Real-IP");
        // 로컬 Nginx가 덮어쓴 단일 주소만 쓴다. 외부 연결의 자기 신고 헤더는 사용하지 않는다.
        if (("127.0.0.1".equals(peer) || "::1".equals(peer) || "0:0:0:0:0:0:0:1".equals(peer))
                && forwarded != null && forwarded.matches("[0-9a-fA-F:.]{3,45}")) {
            return forwarded;
        }
        return peer;
    }

    private void reject(final HttpServletResponse response, final long retryAfter) throws IOException {
        ErrorCode code = ErrorCode.FEEDBACK_REQUEST_LIMIT_EXCEEDED;
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setCharacterEncoding("UTF-8");
        response.setContentType("application/json");
        response.setHeader("Retry-After", Long.toString(retryAfter));
        objectMapper.writeValue(response.getWriter(), new ErrorResponse(code.name(), code.publicMessage()));
    }
}
