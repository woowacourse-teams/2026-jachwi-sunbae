package com.jachwisunbae.admin.acceptance;

import static com.jachwisunbae.admin.support.AdminTestSession.ORIGIN;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jachwisunbae.admin.support.AdminTestSession;
import com.jachwisunbae.support.IntegrationTest;
import com.jachwisunbae.support.TestClock;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

class AdminSessionIntegrationTest extends IntegrationTest {

    private static final String CURRENT = "/api/admin/sessions/current";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired TestClock clock;

    @Test
    void closesSessionOnLogoutAndRejectsItsCookie() throws Exception {
        var cookie = AdminTestSession.login(mvc, jdbc, "operator-logout");
        mvc.perform(get(CURRENT).cookie(cookie)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.adminId").value("operator-logout"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
        mvc.perform(delete(CURRENT).cookie(cookie)).andExpect(status().isForbidden());
        mvc.perform(delete(CURRENT).cookie(cookie).header(HttpHeaders.ORIGIN, ORIGIN))
                .andExpect(status().isNoContent())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Max-Age=0")));
        mvc.perform(get(CURRENT).cookie(cookie)).andExpect(status().isUnauthorized());
    }

    @Test
    void expiresIdleSessionEvenWhenCheckingSessionStatus() throws Exception {
        var cookie = AdminTestSession.login(mvc, jdbc, "operator-idle");
        clock.advance(Duration.ofMinutes(20));
        mvc.perform(get(CURRENT).cookie(cookie)).andExpect(status().isOk());
        clock.advance(Duration.ofMinutes(10));
        mvc.perform(get(CURRENT).cookie(cookie)).andExpect(status().isUnauthorized());
    }

    @Test
    void rotatedPermissionInvalidatesExistingSession() throws Exception {
        var cookie = AdminTestSession.login(mvc, jdbc, "operator-revoked");
        jdbc.update("UPDATE admin_accounts SET session_version = session_version + 1 WHERE admin_id = ?", "operator-revoked");
        mvc.perform(get(CURRENT).cookie(cookie)).andExpect(status().isUnauthorized());
    }

    @Test
    void limitsRepeatedAttemptsForSamePersonalAccount() throws Exception {
        for (int tryCount = 0; tryCount < 8; tryCount++) {
            mvc.perform(wrongCode()).andExpect(status().isUnauthorized());
        }
        mvc.perform(wrongCode()).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("ADMIN_LOGIN_LIMIT"))
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder wrongCode() {
        return post("/api/admin/sessions").header(HttpHeaders.ORIGIN, ORIGIN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"adminId\":\"operator-rate-limit\",\"code\":\"incorrect-admin-code\"}");
    }
}
