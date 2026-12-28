package com.jachwisunbae.feedback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jachwisunbae.feedback.storage.FeedbackStorage;
import com.jachwisunbae.member.repository.MemberRepository;
import com.jachwisunbae.support.IntegrationTest;
import com.jachwisunbae.support.TestClock;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockPart;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

class FeedbackSubmissionIntegrationTest extends IntegrationTest {

    private static final String PATH = "/api/feedbacks";

    @Autowired
    private ObjectMapper mapper;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private MockMvc mvc;
    @Autowired
    private TestClock clock;
    @Autowired
    private MemberRepository members;
    @Autowired
    private TransactionTemplate transactions;
    @MockitoBean
    private FeedbackStorage storage;

    @BeforeEach
    void clearFeedback() {
        jdbc.update("DELETE FROM feedback_attachments");
        jdbc.update("DELETE FROM feedback_upload_attempts");
        jdbc.update("DELETE FROM feedback_submissions");
        jdbc.update("DELETE FROM feedback_daily_quotas");
    }

    @Test
    void authenticatesAndReplaysOnlyIdenticalRequestsForSameMember() throws Exception {
        var member = login();
        var other = login();
        String id = UUID.randomUUID().toString();
        mvc.perform(request(id, "오류")).andExpect(status().isUnauthorized());
        var created = mvc.perform(authenticated(member, request(id, "\u00a0 오류\r\n내용 ")))
                .andExpect(status().isCreated()).andReturn();
        var replay = mvc.perform(authenticated(member, request(id, "오류\n내용")))
                .andExpect(status().isOk()).andReturn();
        assertThat(replay.getResponse().getContentAsString()).isEqualTo(created.getResponse().getContentAsString());
        mvc.perform(authenticated(member, request(id, "다른 의견")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FEEDBACK_SUBMISSION_MISMATCH"));
        mvc.perform(authenticated(other, request(id, "오류\n내용")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("FEEDBACK_NOT_AVAILABLE"));
        assertThat(jdbc.queryForObject("SELECT received_count FROM feedback_daily_quotas", Integer.class)).isEqualTo(1);
    }

    @Test
    void validatesFilesAndRetriesPartialUploadUsingNewObjectKeys() throws Exception {
        var member = login();
        byte[] bytes = png();
        mvc.perform(authenticated(member, request(UUID.randomUUID().toString(), "파일 검증", new byte[]{1, 2})))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FEEDBACK_INVALID_ATTACHMENT"))
                .andExpect(jsonPath("$.errors[0].field").value("screenshots[0]"));

        String id = UUID.randomUUID().toString();
        doAnswer(call -> "feedback/" + call.getArgument(0) + "/" + call.getArgument(1) + "/" + call.getArgument(2))
                .when(storage).key(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyInt(),
                        org.mockito.ArgumentMatchers.anyInt());
        doThrow(new IllegalStateException("민감 파일명"))
                .when(storage).upload(org.mockito.ArgumentMatchers.endsWith("/1/2"), eq("image/png"), any());
        mvc.perform(authenticated(member, request(id, "두 장 첨부", bytes, bytes)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("FEEDBACK_SUBMISSION_FAILED"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM feedback_submissions WHERE state='RECEIVED'", Integer.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM feedback_attachments", Integer.class)).isEqualTo(2);

        mvc.perform(authenticated(member, request(id, "두 장 첨부", bytes, bytes))).andExpect(status().isCreated());
        mvc.perform(authenticated(member, request(id, "두 장 첨부", bytes, bytes))).andExpect(status().isOk());
        verify(storage, times(4)).upload(anyString(), eq("image/png"), any());
        assertThat(jdbc.queryForList("""
                SELECT storage_key FROM feedback_attachments a
                JOIN feedback_upload_attempts t ON a.attempt_id=t.id WHERE t.state='COMMITTED'
                ORDER BY position
                """, String.class)).hasSize(2).allMatch(key -> key.contains("/2/"));
    }

    @Test
    void reservesOneConcurrentAttemptAndAppliesDailyLimitAtSeoulMidnight() throws Exception {
        clock.set(Instant.parse("2026-12-28T14:59:59Z"));
        var member = login();
        String id = UUID.randomUUID().toString();
        byte[] file = png();
        doAnswer(call -> "feedback/" + call.getArgument(0) + "/" + call.getArgument(1) + "/" + call.getArgument(2))
                .when(storage).key(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyInt(),
                        org.mockito.ArgumentMatchers.anyInt());
        CountDownLatch putStarted = new CountDownLatch(1);
        CountDownLatch finishPut = new CountDownLatch(1);
        doAnswer(call -> {
            putStarted.countDown();
            assertThat(finishPut.await(10, TimeUnit.SECONDS)).isTrue();
            return null;
        }).when(storage).upload(anyString(), eq("image/png"), any());

        try (var executor = Executors.newSingleThreadExecutor()) {
            var first = executor.submit(() -> mvc.perform(authenticated(member, request(id, "동시 접수", file)))
                    .andExpect(status().isCreated()).andReturn());
            try {
                assertThat(putStarted.await(10, TimeUnit.SECONDS)).isTrue();
                mvc.perform(authenticated(member, request(id, "동시 접수", file)))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.code").value("FEEDBACK_SUBMISSION_IN_PROGRESS"));
            } finally {
                finishPut.countDown();
            }
            first.get(10, TimeUnit.SECONDS);
        }
        for (int i = 0; i < 4; i++) {
            mvc.perform(authenticated(member, request(UUID.randomUUID().toString(), "한도 시험")))
                    .andExpect(status().isCreated());
        }
        mvc.perform(authenticated(member, request(UUID.randomUUID().toString(), "초과")))
                .andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"));
        mvc.perform(authenticated(member, request(id, "동시 접수", file))).andExpect(status().isOk());
        clock.advance(Duration.ofSeconds(2));
        mvc.perform(authenticated(member, request(UUID.randomUUID().toString(), "새 날짜")))
                .andExpect(status().isCreated());
        verify(storage).upload(anyString(), eq("image/png"), any());
    }

    @Test
    void transfersCompletedFeedbackAndHidesItWhenTargetMemberWithdraws() throws Exception {
        var source = login();
        var target = login();
        String id = UUID.randomUUID().toString();
        mvc.perform(authenticated(source, request(id, "병합 전에 접수한 의견"))).andExpect(status().isCreated());
        mvc.perform(authenticated(target, request(UUID.randomUUID().toString(), "기존 접수"))).andExpect(status().isCreated());
        transactions.executeWithoutResult(status -> {
            members.findByIdForUpdate(source.id()).orElseThrow();
            members.findByIdForUpdate(target.id()).orElseThrow();
            members.mergeOwnedData(source.id(), target.id(), LocalDateTime.now(clock));
        });
        assertThat(jdbc.queryForObject("SELECT received_count FROM feedback_daily_quotas", Integer.class)).isEqualTo(2);
        mvc.perform(authenticated(target, request(id, "병합 전에 접수한 의견"))).andExpect(status().isOk());
        mvc.perform(delete("/api/members/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + target.token()))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM feedback_submissions
                WHERE state='HIDDEN' AND content IS NULL AND request_fingerprint IS NULL
                """, Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM feedback_upload_attempts WHERE state='PURGE_PENDING'
                """, Integer.class)).isEqualTo(2);
    }

    private Login login() throws Exception {
        var response = mvc.perform(post("/api/auth/login")).andExpect(status().isOk()).andReturn();
        var data = mapper.readTree(response.getResponse().getContentAsString()).path("data");
        return new Login(data.path("member").path("memberId").asLong(), data.path("accessToken").asText());
    }

    private MockMultipartHttpServletRequestBuilder request(final String id, final String content,
                                                           final byte[]... screenshots) throws Exception {
        var metadata = new MockPart("feedback", mapper.writeValueAsString(Map.of(
                "submissionId", id, "type", "BUG", "content", content)).getBytes(StandardCharsets.UTF_8));
        metadata.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        var request = multipart(PATH).part(metadata);
        for (byte[] file : screenshots) {
            var screenshot = new MockPart("screenshots", "sample.png", file);
            screenshot.getHeaders().setContentType(MediaType.IMAGE_PNG);
            request.part(screenshot);
        }
        return request;
    }

    private MockMultipartHttpServletRequestBuilder authenticated(final Login member,
                                                                   final MockMultipartHttpServletRequestBuilder request) {
        request.header(HttpHeaders.AUTHORIZATION, "Bearer " + member.token());
        return request;
    }

    private byte[] png() throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB), "png", bytes);
        return bytes.toByteArray();
    }

    private record Login(long id, String token) {
    }
}
