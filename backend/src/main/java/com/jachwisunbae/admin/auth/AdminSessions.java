package com.jachwisunbae.admin.auth;

import com.jachwisunbae.admin.auth.AdminSessionRepository.Account;
import com.jachwisunbae.admin.auth.AdminSessionRepository.Session;
import com.jachwisunbae.common.exception.client.AuthenticationFailedException;
import com.jachwisunbae.common.exception.errorcode.ErrorCode;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Optional;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AdminSessions {

    public static final Duration LIFETIME = Duration.ofHours(8);
    private static final Duration IDLE = Duration.ofMinutes(30);
    private static final Duration TOUCH_INTERVAL = Duration.ofMinutes(1);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
    private final SecureRandom random = new SecureRandom();
    private final String unknownAccountHash = encoder.encode(newToken());
    private final AdminSessionRepository repository;
    private final AdminLoginAttempts attempts;
    private final Clock clock;

    AdminSessions(AdminSessionRepository repository, AdminLoginAttempts attempts, Clock clock) {
        this.repository = repository;
        this.attempts = attempts;
        this.clock = clock;
    }

    public Login login(String adminId, String code) {
        attempts.checkAccount(adminId);
        Optional<Account> account = repository.account(adminId);
        String hash = account.map(Account::codeHash).orElse(unknownAccountHash);
        if (!encoder.matches(code, hash)) {
            throw denied();
        }
        Account enabled = account.filter(Account::enabled).orElseThrow(AdminSessions::denied);
        String token = newToken();
        LocalDateTime now = LocalDateTime.now(clock);
        Session session = new Session(adminId, now.plus(LIFETIME), now.plus(IDLE));
        if (!repository.create(digest(token), adminId, enabled, session)) {
            throw denied();
        }
        return new Login(token, toPrincipal(session));
    }

    public Optional<Principal> authenticate(String token, boolean extendIdle) {
        if (!validToken(token)) {
            return Optional.empty();
        }
        byte[] digest = digest(token);
        LocalDateTime now = LocalDateTime.now(clock);
        return repository.find(digest, now).map(session -> {
            LocalDateTime desired = now.plus(IDLE);
            if (extendIdle && session.idleExpiresAt().isBefore(desired.minus(TOUCH_INTERVAL))
                    && session.idleExpiresAt().isBefore(session.expiresAt())) {
                repository.extendIdle(digest, now, desired);
            }
            return toPrincipal(session);
        });
    }

    public void revoke(String token) {
        if (validToken(token)) {
            repository.delete(digest(token));
        }
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1H")
    void deleteExpired() {
        repository.deleteExpired(LocalDateTime.now(clock));
    }

    private String newToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static byte[] digest(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(Base64.getUrlDecoder().decode(token));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 사용 불가", unavailable);
        }
    }

    private static boolean validToken(String token) {
        // 마지막 글자의 남는 비트가 0인 정규 base64url 인코딩만 받는다.
        return token != null && token.matches("[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048]");
    }

    private static Principal toPrincipal(Session session) {
        return new Principal(session.adminId(), session.expiresAt().toInstant(ZoneOffset.UTC),
                session.idleExpiresAt().toInstant(ZoneOffset.UTC));
    }

    private static AuthenticationFailedException denied() {
        return new AuthenticationFailedException(ErrorCode.ADMIN_ACCESS_DENIED, "관리자 인증 실패");
    }

    public record Principal(String adminId, Instant expiresAt, Instant idleExpiresAt) {
    }

    public record Login(String token, Principal principal) {
    }
}
