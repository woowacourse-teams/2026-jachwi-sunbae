package com.jachwisunbae.admin.acceptance;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jachwisunbae.admin.support.AdminTestSession;
import com.jachwisunbae.support.IntegrationTest;
import com.jachwisunbae.support.TestClock;
import java.time.Instant;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

class AdminDashboardIntegrationTest extends IntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired TestClock clock;

    @Test
    void countsRetainedCreationsAtKstStartWithoutCountingThemAsActive() throws Exception {
        clock.set(Instant.parse("2027-01-01T15:00:00Z"));
        var admin = AdminTestSession.login(mvc, jdbc, "operator-dashboard");
        var first = LocalDateTime.parse("2026-12-25T15:00:00");
        var today = LocalDateTime.parse("2027-01-01T15:00:00");
        member(101, first.minusSeconds(1), false);
        member(102, first, true);
        member(103, today, false);
        jdbc.update("""
                INSERT INTO properties (id, member_id, name, created_at, deleted_at)
                VALUES (1001, 102, '기간 방 기록', ?, ?)
                """, first, today);

        mvc.perform(get("/api/admin/dashboard").param("days", "7").cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.from").value("2026-12-26"))
                .andExpect(jsonPath("$.data.to").value("2027-01-01"))
                .andExpect(jsonPath("$.data.daily.length()").value(7))
                .andExpect(jsonPath("$.data.daily[0].newAccounts").value(1))
                .andExpect(jsonPath("$.data.daily[0].newRecords").value(1))
                .andExpect(jsonPath("$.data.daily[6].newAccounts").value(0))
                .andExpect(jsonPath("$.data.summary.activeAccounts").value(2))
                .andExpect(jsonPath("$.data.summary.activeProperties").value(0))
                .andExpect(jsonPath("$.data.summary.newAccountsToday").value(1));
    }

    private void member(long id, LocalDateTime created, boolean deleted) {
        jdbc.update("INSERT INTO members (id, created_at, updated_at, deleted_at) VALUES (?, ?, ?, ?)",
                id, created, created, deleted ? created.plusDays(1) : null);
    }
}
