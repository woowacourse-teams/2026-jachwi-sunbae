package com.jachwisunbae.admin.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.jachwisunbae.common.exception.errorcode.ErrorCode;
import com.jachwisunbae.common.exception.server.ServiceUnavailableException;
import com.jachwisunbae.common.exception.server.UpstreamServiceException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import org.springframework.stereotype.Service;

@Service
public class AdminTrafficService {

    private static final int INTERNAL_COHORT = 520731;
    private static final String QUERY = """
            WITH observed AS (
                SELECT toDate(toTimeZone(timestamp, 'Asia/Seoul')) AS day,
                    ifNull(nullIf(toString(person_id), '00000000-0000-0000-0000-000000000000'),
                           concat('anonymous:', distinct_id)) AS visitor,
                    event
                FROM events
                WHERE timestamp >= toDateTime(%d) AND timestamp < toDateTime(%d)
                    AND properties.environment = 'production'
                    AND coalesce(properties.traffic_type, 'external') NOT IN ('test', 'development')
                    AND NOT (person_id IN COHORT %d)
                    AND coalesce(toString(properties.mock_data), 'false') NOT IN ('true', '1')
            )
            SELECT 'period' AS bucket,
                countIf(viewed) AS visitors, countIf(viewed AND created) AS converted,
                countIf(opened) AS mapVisitors, countIf(searched) AS searches,
                countIf(selected) AS areaSelections, countIf(routed) AS routeViews,
                count() AS observedCount
            FROM (
                SELECT visitor, max(event = '$pageview') AS viewed, max(event = 'property_created') AS created,
                    max(event = 'neighborhood_feature_viewed') AS opened,
                    max(event = 'neighborhood_search_submitted') AS searched,
                    max(event = 'neighborhood_area_selected') AS selected,
                    max(event = 'commute_route_viewed') AS routed
                FROM observed GROUP BY visitor
            )
            UNION ALL
            SELECT toString(day) AS bucket, uniqExactIf(visitor, event = '$pageview') AS visitors,
                0 AS converted, 0 AS mapVisitors, 0 AS searches, 0 AS areaSelections, 0 AS routeViews,
                count() AS observedCount
            FROM observed GROUP BY day
            """;
    private static final List<String> COLUMNS = List.of("bucket", "visitors", "converted", "mapVisitors",
            "searches", "areaSelections", "routeViews", "observedCount");

    private final AdminPostHogQueryClient client;
    private final Clock clock;
    private final Semaphore permits = new Semaphore(2);
    private final Cache<AdminDateRange, Traffic> recent = Caffeine.newBuilder()
            .maximumSize(6).expireAfterWrite(Duration.ofMinutes(2)).build();

    public AdminTrafficService(AdminPostHogQueryClient client, Clock clock) {
        this.client = client;
        this.clock = clock;
    }

    public Traffic load(int days) {
        return recent.get(AdminDateRange.completed(clock, days), this::fetch);
    }

    private Traffic fetch(AdminDateRange range) {
        if (!permits.tryAcquire()) {
            throw new ServiceUnavailableException(ErrorCode.ADMIN_POSTHOG_RATE_LIMITED, "대시보드 동시 집계 제한");
        }
        try {
            return parse(range, client.request(QUERY.formatted(range.startUtc().toEpochSecond(ZoneOffset.UTC),
                    range.endUtc().toEpochSecond(ZoneOffset.UTC), INTERNAL_COHORT)));
        } finally {
            permits.release();
        }
    }

    private Traffic parse(AdminDateRange range, JsonNode response) {
        if (response == null || !response.path("results").isArray()
                || !columnsMatch(response.path("columns"))
                || response.path("query_status").path("complete").isBoolean()
                && !response.path("query_status").path("complete").asBoolean()) {
            throw unavailable();
        }
        Map<LocalDate, Long> daily = new HashMap<>();
        JsonNode total = null;
        for (JsonNode row : response.path("results")) {
            if (!row.isArray() || row.size() != COLUMNS.size() || !row.get(0).isTextual()) {
                throw unavailable();
            }
            String bucket = row.get(0).textValue();
            if ("period".equals(bucket)) {
                if (total != null) throw unavailable();
                total = row;
            } else {
                LocalDate day = date(bucket);
                if (day.isBefore(range.firstDay()) || !day.isBefore(range.endExclusive())
                        || daily.putIfAbsent(day, number(row, 1)) != null) {
                    throw unavailable();
                }
            }
        }
        if (total == null) throw unavailable();
        boolean collected = number(total, 7) > 0;
        long visitors = number(total, 1);
        long converted = number(total, 2);
        if (converted > visitors) throw unavailable();
        return new Traffic(clock.instant(), collected, visitors, converted, number(total, 3), number(total, 4),
                number(total, 5), number(total, 6),
                range.firstDay().datesUntil(range.endExclusive()).map(day -> new DailyVisitors(day, daily.get(day))).toList());
    }

    private static boolean columnsMatch(JsonNode columns) {
        if (!columns.isArray() || columns.size() != COLUMNS.size()) return false;
        for (int index = 0; index < COLUMNS.size(); index++) {
            if (!COLUMNS.get(index).equals(columns.get(index).asText())) return false;
        }
        return true;
    }

    private static LocalDate date(String value) {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException malformed) {
            throw unavailable();
        }
    }

    private static long number(JsonNode row, int index) {
        JsonNode value = row.get(index);
        if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < 0) throw unavailable();
        return value.longValue();
    }

    private static UpstreamServiceException unavailable() {
        return new UpstreamServiceException(ErrorCode.ADMIN_POSTHOG_UNAVAILABLE, "대시보드 집계 응답 오류");
    }

    public record Traffic(Instant fetchedAt, boolean collected, long visitors, long converted, long mapVisitors,
                          long searches, long areaSelections, long routeViews, List<DailyVisitors> daily) {
    }

    public record DailyVisitors(LocalDate day, Long visitors) {
    }
}
