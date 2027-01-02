package com.jachwisunbae.admin.auth;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.jachwisunbae.common.exception.client.RateLimitExceededException;
import com.jachwisunbae.common.exception.errorcode.ErrorCode;
import java.time.Duration;
import org.springframework.stereotype.Component;

@Component
public class AdminLoginAttempts {

    public static final Duration WINDOW = Duration.ofMinutes(5);
    private final Cache<String, Window> addresses = windows();
    private final Cache<String, Window> accounts = windows();

    public void checkAddress(String address) {
        consume(addresses, address, 30);
    }

    void checkAccount(String adminId) {
        consume(accounts, adminId, 8);
    }

    private static Cache<String, Window> windows() {
        return Caffeine.newBuilder().maximumSize(10_000).expireAfterWrite(WINDOW).build();
    }

    private static void consume(Cache<String, Window> cache, String key, int limit) {
        long now = System.nanoTime();
        Window window = cache.asMap().compute(key, (ignored, previous) -> {
            if (previous == null || now - previous.started() >= WINDOW.toNanos()) {
                return new Window(now, 1);
            }
            if (previous.count() > limit) {
                return previous;
            }
            return new Window(previous.started(), previous.count() + 1);
        });
        if (window.count() > limit) {
            throw new RateLimitExceededException(ErrorCode.ADMIN_LOGIN_LIMIT, "관리자 인증 시도 제한");
        }
    }

    private record Window(long started, int count) {
    }
}
