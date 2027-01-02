package com.jachwisunbae.admin.service;

import com.jachwisunbae.common.exception.client.InvalidInputException;
import com.jachwisunbae.common.exception.errorcode.ErrorCode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

record AdminDateRange(LocalDate firstDay, LocalDate endExclusive) {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    static AdminDateRange completed(Clock clock, int days) {
        if (days != 7 && days != 30 && days != 90) {
            throw new InvalidInputException(ErrorCode.ADMIN_PERIOD_INVALID, "관리자 집계 기간은 7, 30, 90일만 지원");
        }
        LocalDate today = LocalDate.now(clock.withZone(KST));
        return new AdminDateRange(today.minusDays(days), today);
    }

    LocalDateTime startUtc() {
        return utc(firstDay);
    }

    LocalDateTime endUtc() {
        return utc(endExclusive);
    }

    private static LocalDateTime utc(LocalDate date) {
        return date.atStartOfDay(KST).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }
}
