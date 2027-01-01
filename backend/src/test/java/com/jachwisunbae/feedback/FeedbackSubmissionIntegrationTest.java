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
import com.jachwisunbae.admin.support.AdminTestCodes;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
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

    @DynamicPropertySource
    static void adminCodes(final DynamicPropertyRegistry registry) {
        registry.add("ADMIN_ACCESS_CODES", AdminTestCodes::configured);
    }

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

        String admin = "Admin " + AdminTestCodes.code(0);
        mvc.perform(get(ADMIN_PATH).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data[0].id").value(id.toString()));
        mvc.perform(updateStatus(id, "PENDING").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isBadRequest());
        mvc.perform(updateStatus(id, "CLOSED").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isNoContent());
        mvc.perform(updateStatus(id, "CLOSED").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isNoContent());
        mvc.perform(updateStatus(UUID.randomUUID(), "CLOSED").header(HttpHeaders.AUTHORIZATION, admin))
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
        String admin = "Admin " + AdminTestCodes.code(0);
        mvc.perform(get(ADMIN_PATH + "/{id}", id).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.id").value(id.toString()))
                .andExpect(jsonPath("$.data.type").value("BUG"))
                .andExpect(jsonPath("$.data.content").value("의견 원문"))
                .andExpect(jsonPath("$.data.status").value("NEW"))
                .andExpect(jsonPath("$.data.createdAt").isString())
                .andExpect(jsonPath("$.data.memberId").doesNotHaveJsonPath());
        mvc.perform(updateStatus(id, "IN_REVIEW").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isNoContent());
        mvc.perform(get(ADMIN_PATH + "/{id}", id).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_REVIEW"));
        mvc.perform(get(ADMIN_PATH + "/{id}", UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("FEEDBACK_NOT_AVAILABLE"));
    }

    @Test
    void tracksWhenFeedbackStatusChanges() throws Exception {
        Instant created = Instant.parse("2026-12-28T07:00:00Z");
        clock.set(created);
        String member = login();
        String admin = "Admin " + AdminTestCodes.code(0);
        UUID id = UUID.randomUUID();
        mvc.perform(submission(id, "의견").header(HttpHeaders.AUTHORIZATION, member))
                .andExpect(status().isCreated());
        mvc.perform(get(ADMIN_PATH + "/{id}", id).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.data.updatedAt").value(created.toString()));

        Instant reviewed = created.plusSeconds(60);
        clock.set(reviewed);
        mvc.perform(updateStatus(id, "IN_REVIEW").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isNoContent());
        clock.advance(Duration.ofMinutes(1));
        mvc.perform(updateStatus(id, "IN_REVIEW").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isNoContent());
        mvc.perform(get(ADMIN_PATH + "/{id}", id).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.data.createdAt").value(created.toString()))
                .andExpect(jsonPath("$.data.updatedAt").value(reviewed.toString()));
    }

    @Test
    void expirationAndWithdrawalRemoveFeedback() throws Exception {
        String member = login();
        UUID expiredId = UUID.randomUUID();
        UUID withdrawnId = UUID.randomUUID();
        mvc.perform(submission(expiredId, "만료될 의견").header(HttpHeaders.AUTHORIZATION, member))
                .andExpect(status().isCreated());
        clock.advance(Duration.ofDays(180));
        String admin = "Admin " + AdminTestCodes.code(0);
        mvc.perform(get(ADMIN_PATH).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(get(ADMIN_PATH + "/{id}", expiredId).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isNotFound());
        mvc.perform(updateStatus(expiredId, "CLOSED").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isNotFound());
        feedbackService.deleteExpired();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM feedback WHERE id = ?", Integer.class, expiredId.toString()))
                .isZero();

        member = login();
        mvc.perform(submission(withdrawnId, "삭제될 의견").header(HttpHeaders.AUTHORIZATION, member))
                .andExpect(status().isCreated());
        mvc.perform(delete("/api/members/me").header(HttpHeaders.AUTHORIZATION, member))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM feedback WHERE id = ?", Integer.class,
                withdrawnId.toString())).isZero();
        mvc.perform(get(ADMIN_PATH + "/{id}", withdrawnId).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isNotFound());
    }

    private String login() throws Exception {
        var result = mvc.perform(post("/api/auth/login")).andExpect(status().isOk()).andReturn();
        return "Bearer " + mapper.readTree(result.getResponse().getContentAsString()).path("data").path("accessToken").asText();
    }

    private MockHttpServletRequestBuilder submission(final UUID id, final String content) throws Exception {
        return post(PATH).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("submissionId", id, "type", "BUG", "content", content)));
    }

    private MockHttpServletRequestBuilder updateStatus(final UUID id, final String state) throws Exception {
        return patch(ADMIN_PATH + "/{id}/status", id).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("status", state)));
    }
}
