package com.jachwisunbae.admin.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jachwisunbae.admin.auth.AdminLoginAttempts;
import com.jachwisunbae.admin.auth.AdminSessions;
import com.jachwisunbae.common.exception.client.RateLimitExceededException;
import com.jachwisunbae.common.exception.errorcode.ErrorCode;
import com.jachwisunbae.common.web.ApiRequestPath;
import com.jachwisunbae.common.web.ClientAddress;
import com.jachwisunbae.common.web.error.ErrorResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class AdminAuthenticationFilter extends OncePerRequestFilter {

    public static final String PRINCIPAL = "jachwi.admin.session";
    public static final String COOKIE = "jachwi_admin_session";
    public static final String SESSIONS = "/api/admin/sessions";
    public static final String CURRENT_SESSION = SESSIONS + "/current";
    private final AdminSessions sessions;
    private final AdminLoginAttempts attempts;
    private final ObjectMapper mapper;
    private final List<String> allowedOrigins;

    public AdminAuthenticationFilter(AdminSessions sessions, AdminLoginAttempts attempts, ObjectMapper mapper,
                                     @Value("${app.cors.allowed-origins}") List<String> allowedOrigins) {
        this.sessions = sessions;
        this.attempts = attempts;
        this.mapper = mapper;
        this.allowedOrigins = List.copyOf(allowedOrigins);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !ApiRequestPath.isWithin(request, "/api/admin");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        String method = request.getMethod();
        String path = ApiRequestPath.resolve(request);
        // 브라우저가 제공하는 정확한 Origin을 모든 쓰기 요청에서 검증한다.
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        if (!List.of("GET", "HEAD", "OPTIONS").contains(method)
                && (origin == null || !allowedOrigins.contains(origin))) {
            reject(response, HttpServletResponse.SC_FORBIDDEN, ErrorCode.ADMIN_ORIGIN_DENIED);
            return;
        }
        if ("POST".equals(method) && SESSIONS.equals(path)) {
            try {
                attempts.checkAddress(ClientAddress.from(request));
            } catch (RateLimitExceededException limited) {
                response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(AdminLoginAttempts.WINDOW.toSeconds()));
                reject(response, 429, ErrorCode.ADMIN_LOGIN_LIMIT);
                return;
            }
            chain.doFilter(request, response);
            return;
        }
        if ("DELETE".equals(method) && CURRENT_SESSION.equals(path)) {
            chain.doFilter(request, response);
            return;
        }
        AdminSessions.Principal principal;
        try {
            principal = sessions.authenticate(token(request), !CURRENT_SESSION.equals(path)).orElse(null);
        } catch (DataAccessException unavailable) {
            reject(response, HttpServletResponse.SC_SERVICE_UNAVAILABLE, ErrorCode.INTERNAL_SERVER_ERROR);
            return;
        }
        if (principal == null) {
            reject(response, HttpServletResponse.SC_UNAUTHORIZED, ErrorCode.ADMIN_ACCESS_DENIED);
            return;
        }
        request.setAttribute(PRINCIPAL, principal);
        chain.doFilter(request, response);
    }

    public static String token(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (COOKIE.equals(cookie.getName())) {
                    return cookie.getValue();
                }
            }
        }
        return null;
    }

    private void reject(HttpServletResponse response, int status, ErrorCode code) throws IOException {
        response.setStatus(status);
        response.setCharacterEncoding("UTF-8");
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        mapper.writeValue(response.getWriter(), new ErrorResponse(code.name(), code.publicMessage()));
    }
}
