package com.jachwisunbae.feedback.service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

final class FeedbackDailyQuota {

    static final int LIMIT = 5;
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private FeedbackDailyQuota() {
    }

    static LocalDate dateAt(final LocalDateTime utc) {
        return utc.atOffset(ZoneOffset.UTC).atZoneSameInstant(SEOUL).toLocalDate();
    }

    static long secondsUntilReset(final LocalDateTime utc) {
        var seoul = utc.atOffset(ZoneOffset.UTC).atZoneSameInstant(SEOUL);
        Duration remaining = Duration.between(seoul, seoul.toLocalDate().plusDays(1).atStartOfDay(SEOUL));
        return Math.max(1, remaining.toSeconds() + (remaining.getNano() == 0 ? 0 : 1));
    }
}
