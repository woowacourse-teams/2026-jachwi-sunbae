package com.jachwisunbae.admin.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class AdminTrafficServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-01-01T15:00:00Z"), ZoneOffset.UTC);
    private final RestClient.Builder builder = RestClient.builder().baseUrl("https://us.posthog.com");
    private final MockRestServiceServer upstream = MockRestServiceServer.bindTo(builder).build();
    private final AdminTrafficService service = new AdminTrafficService(
            new AdminPostHogQueryClient(builder.build(), "test-only-key"), CLOCK);

    @Test
    void keepsPeriodUniqueVisitorsSeparateFromDailyTotalsAndReusesRecentAggregate() {
        reply("""
                [["period",3,1,2,1,1,1,3], ["2026-12-26",2,0,0,0,0,0,5], ["2026-12-27",2,0,0,0,0,0,3],
                 ["2026-12-28",0,0,0,0,0,0,2]]
                """);
        var traffic = service.load(7);
        assertThat(traffic.visitors()).isEqualTo(3);
        assertThat(traffic.converted()).isEqualTo(1);
        assertThat(traffic.collected()).isTrue();
        assertThat(traffic.daily()).hasSize(7)
                .contains(new AdminTrafficService.DailyVisitors(LocalDate.parse("2026-12-28"), 0L),
                        new AdminTrafficService.DailyVisitors(LocalDate.parse("2026-12-29"), null));
        assertThat(service.load(7)).isEqualTo(traffic);
        upstream.verify();
    }

    @Test
    void reportsMissingCollectionWhenNoProductionEventsWereObserved() {
        reply("[[\"period\",0,0,0,0,0,0,0]]");
        var traffic = service.load(7);
        assertThat(traffic.collected()).isFalse();
        assertThat(traffic.daily()).allSatisfy(day -> assertThat(day.visitors()).isNull());
    }

    private void reply(String rows) {
        upstream.expect(requestTo("https://us.posthog.com/api/projects/579863/query/"))
                .andRespond(withSuccess("""
                        {"columns":["bucket","visitors","converted","mapVisitors","searches","areaSelections",
                         "routeViews","observedCount"],"results":%s}
                        """.formatted(rows), MediaType.APPLICATION_JSON));
    }
}
