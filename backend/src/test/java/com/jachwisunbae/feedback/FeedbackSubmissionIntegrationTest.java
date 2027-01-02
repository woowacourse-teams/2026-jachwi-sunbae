package com.jachwisunbae.feedback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jachwisunbae.admin.support.AdminTestSession;
import jakarta.servlet.http.Cookie;
import com.jachwisunbae.feedback.service.FeedbackService;
import com.jachwisunbae.support.IntegrationTest;
import com.jachwisunbae.support.TestClock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class FeedbackSubmissionIntegrationTest extends IntegrationTest {

    private static final String PATH = "/api/feedbacks";
    private static final String ADMIN_PATH = "/api/admin/feedbacks";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired TestClock clock;
    @Autowired FeedbackService feedbackService;

    @Test
    void submitsAndListsOnlyOwnFeedback() throws Exception {
        String member = login();
        String anotherMember = login();
        UUID id = UUID.randomUUID();
        mvc.perform(submission(id, "의견")).andExpect(status().isUnauthorized());
        mvc.perform(submission(id, "  의견  ").header(HttpHeaders.AUTHORIZATION, member))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data").value(id.toString()));
        mvc.perform(get(PATH).header(HttpHeaders.AUTHORIZATION, member))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data[0].id").value(id.toString()))
                .andExpect(jsonPath("$.data[0].content").value("의견"))
                .andExpect(jsonPath("$.data[0].status").value("NEW"));
        mvc.perform(get(PATH).header(HttpHeaders.AUTHORIZATION, anotherMember))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(get(PATH).param("page", "-1").header(HttpHeaders.AUTHORIZATION, member))
                .andExpect(status().isBadRequest());
    }

    @Test
    void sameRequestOnlyCreatesOneRow() throws Exception {
        String member = login();
        UUID id = UUID.randomUUID();
        mvc.perform(submission(id, "의견").header(HttpHeaders.AUTHORIZATION, member))
                .andExpect(status().isCreated());
        mvc.perform(submission(id, "의견").header(HttpHeaders.AUTHORIZATION, member))
                .andExpect(status().isOk());
        mvc.perform(submission(id, "다른 의견").header(HttpHeaders.AUTHORIZATION, member))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FEEDBACK_SUBMISSION_MISMATCH"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM feedback WHERE id = ?", Integer.class, id.toString()))
                .isOne();
    }

    @Test
    void onlyAdminCanReadAllAndChangeStatus() throws Exception {
        String member = login();
        UUID id = UUID.randomUUID();
        mvc.perform(submission(id, "의견").header(HttpHeaders.AUTHORIZATION, member))
                .andExpect(status().isCreated());
        mvc.perform(get(ADMIN_PATH).header(HttpHeaders.AUTHORIZATION, member)).andExpect(status().isUnauthorized());
        mvc.perform(updateStatus(id, "CLOSED").header(HttpHeaders.AUTHORIZATION, member))
                .andExpect(status().isUnauthorized());

        Cookie admin = AdminTestSession.login(mvc, jdbc, "operator-review");
        mvc.perform(get(ADMIN_PATH).cookie(admin))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.items[*].id").value(org.hamcrest.Matchers.hasItem(id.toString())));
        mvc.perform(updateStatus(id, "PENDING").cookie(admin))
                .andExpect(status().isBadRequest());
        mvc.perform(updateStatus(id, "CLOSED").cookie(admin))
                .andExpect(status().isNoContent());
        mvc.perform(review(id, "CLOSED", "", 1).cookie(admin))
                .andExpect(status().isNoContent());
        mvc.perform(review(id, "IN_REVIEW", "이전 내용으로 덮기", 0).cookie(admin))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("FEEDBACK_REVIEW_CONFLICT"));
        mvc.perform(get(ADMIN_PATH + "/{id}", id).cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.note").value(""))
                .andExpect(jsonPath("$.data.history.length()").value(1))
                .andExpect(jsonPath("$.data.history[0].adminId").value("operator-review"))
                .andExpect(jsonPath("$.data.history[0].previousStatus").value("NEW"))
                .andExpect(jsonPath("$.data.history[0].nextStatus").value("CLOSED"));
        var anotherAdmin = AdminTestSession.login(mvc, jdbc, "another-reviewer");
        mvc.perform(patch(ADMIN_PATH + "/{id}", id).cookie(anotherAdmin)
                        .header(HttpHeaders.ORIGIN, AdminTestSession.ORIGIN).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"IN_REVIEW\",\"note\":\"\",\"version\":1,\"expectedAdminId\":\"operator-review\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(updateStatus(UUID.randomUUID(), "CLOSED").cookie(admin))
                .andExpect(status().isNotFound());
        mvc.perform(get(PATH).header(HttpHeaders.AUTHORIZATION, member))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].status").value("CLOSED"));
    }

    @Test
    void onlyAdminCanReadFeedbackDetail() throws Exception {
        String member = login();
        UUID id = UUID.randomUUID();
        mvc.perform(submission(id, "의견 원문").header(HttpHeaders.AUTHORIZATION, member))
                .andExpect(status().isCreated());

        mvc.perform(get(ADMIN_PATH + "/{id}", id))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(ADMIN_PATH + "/{id}", id).header(HttpHeaders.AUTHORIZATION, member))
                .andExpect(status().isUnauthorized());
        Cookie admin = AdminTestSession.login(mvc, jdbc, "operator-detail");
        mvc.perform(get(ADMIN_PATH + "/{id}", id).cookie(admin))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.feedback.id").value(id.toString()))
                .andExpect(jsonPath("$.data.feedback.type").value("BUG"))
                .andExpect(jsonPath("$.data.feedback.content").value("의견 원문"))
                .andExpect(jsonPath("$.data.feedback.status").value("NEW"))
                .andExpect(jsonPath("$.data.feedback.createdAt").isString())
                .andExpect(jsonPath("$.data.feedback.memberId").doesNotHaveJsonPath());
        mvc.perform(updateStatus(id, "IN_REVIEW").cookie(admin))
                .andExpect(status().isNoContent());
        mvc.perform(get(ADMIN_PATH + "/{id}", id).cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.feedback.status").value("IN_REVIEW"));
        mvc.perform(get(ADMIN_PATH + "/{id}", UUID.randomUUID()).cookie(admin))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("FEEDBACK_NOT_AVAILABLE"));
    }

    @Test
    void tracksWhenFeedbackStatusChanges() throws Exception {
        Instant created = Instant.parse("2026-12-28T07:00:00Z");
        clock.set(created);
        String member = login();
        Cookie admin = AdminTestSession.login(mvc, jdbc, "operator-timestamp");
        UUID id = UUID.randomUUID();
        mvc.perform(submission(id, "의견").header(HttpHeaders.AUTHORIZATION, member))
                .andExpect(status().isCreated());
        mvc.perform(get(ADMIN_PATH + "/{id}", id).cookie(admin))
                .andExpect(jsonPath("$.data.feedback.updatedAt").value(created.toString()));

        Instant reviewed = created.plusSeconds(60);
        clock.set(reviewed);
        mvc.perform(updateStatus(id, "IN_REVIEW").cookie(admin))
                .andExpect(status().isNoContent());
        clock.advance(Duration.ofMinutes(1));
        mvc.perform(review(id, "IN_REVIEW", "", 1).cookie(admin))
                .andExpect(status().isNoContent());
        mvc.perform(get(ADMIN_PATH + "/{id}", id).cookie(admin))
                .andExpect(jsonPath("$.data.feedback.createdAt").value(created.toString()))
                .andExpect(jsonPath("$.data.feedback.updatedAt").value(reviewed.toString()));
    }

    @Test
    void expirationAndWithdrawalRemoveFeedback() throws Exception {
        String member = login();
        UUID expiredId = UUID.randomUUID();
        UUID withdrawnId = UUID.randomUUID();
        mvc.perform(submission(expiredId, "만료될 의견").header(HttpHeaders.AUTHORIZATION, member))
                .andExpect(status().isCreated());
        clock.advance(Duration.ofDays(180));
        Cookie admin = AdminTestSession.login(mvc, jdbc, "operator-expiration");
        mvc.perform(get(ADMIN_PATH).cookie(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty());
        mvc.perform(get(ADMIN_PATH + "/{id}", expiredId).cookie(admin))
                .andExpect(status().isNotFound());
        mvc.perform(updateStatus(expiredId, "CLOSED").cookie(admin))
                .andExpect(status().isNotFound());
        feedbackService.deleteExpired();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM feedback WHERE id = ?", Integer.class, expiredId.toString()))
                .isZero();

        member = login();
        mvc.perform(submission(withdrawnId, "삭제될 의견").header(HttpHeaders.AUTHORIZATION, member))
                .andExpect(status().isCreated());
        mvc.perform(review(withdrawnId, "IN_REVIEW", "테스트 내부 메모", 0).cookie(admin))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/api/members/me").header(HttpHeaders.AUTHORIZATION, member))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM feedback WHERE id = ?", Integer.class,
                withdrawnId.toString())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM feedback_reviews WHERE feedback_id = ?", Integer.class,
                withdrawnId.toString())).isZero();
        mvc.perform(get(ADMIN_PATH + "/{id}", withdrawnId).cookie(admin))
                .andExpect(status().isNotFound());
    }

    @Test
    void filtersByCategoryKstDayAndLiteralContentBeforePaging() throws Exception {
        clock.set(Instant.parse("2026-12-31T15:00:00Z"));
        String member = login();
        Cookie admin = AdminTestSession.login(mvc, jdbc, "operator-search");
        for (int index = 0; index < 11; index++) {
            mvc.perform(submission(UUID.randomUUID(), "고유검색 100% " + index).header(HttpHeaders.AUTHORIZATION, member))
                    .andExpect(status().isCreated());
        }
        mvc.perform(submission(UUID.randomUUID(), "고유검색 100개").header(HttpHeaders.AUTHORIZATION, member))
                .andExpect(status().isCreated());
        mvc.perform(post(ADMIN_PATH + "/search").cookie(admin).header(HttpHeaders.ORIGIN, AdminTestSession.ORIGIN)
                        .param("type", "BUG").param("status", "NEW").param("from", "2027-01-01").param("to", "2027-01-01")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"고유검색 100%\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(11))
                .andExpect(jsonPath("$.data.items.length()").value(10));
        mvc.perform(get(ADMIN_PATH).cookie(admin).param("type", "SUGGESTION").param("from", "2027-01-01"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty());
        mvc.perform(post(ADMIN_PATH + "/search").cookie(admin).header(HttpHeaders.ORIGIN, AdminTestSession.ORIGIN)
                        .param("type", "BUG").param("to", "2027-01-01").param("page", "1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"고유검색 100%\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(11))
                .andExpect(jsonPath("$.data.items.length()").value(1));
    }

    private String login() throws Exception {
        var result = mvc.perform(post("/api/auth/login")).andExpect(status().isOk()).andReturn();
        return "Bearer " + mapper.readTree(result.getResponse().getContentAsString()).path("data").path("accessToken").asText();
    }

    private MockHttpServletRequestBuilder submission(final UUID id, final String content) throws Exception {
        return post(PATH).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("submissionId", id, "type", "BUG", "content", content)));
    }

    private MockHttpServletRequestBuilder updateStatus(UUID id, String state) throws Exception {
        return review(id, state, "", 0);
    }

    private MockHttpServletRequestBuilder review(UUID id, String state, String note, long version) throws Exception {
        return patch(ADMIN_PATH + "/{id}", id).contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.ORIGIN, AdminTestSession.ORIGIN)
                .content(mapper.writeValueAsString(Map.of("status", state, "note", note, "version", version)));
    }
}
