package com.jachwisunbae.feedback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.endsWith;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jachwisunbae.feedback.service.FeedbackCleanupService;
import com.jachwisunbae.feedback.storage.FeedbackStorage;
import com.jachwisunbae.member.repository.MemberRepository;
import com.jachwisunbae.support.IntegrationTest;
import com.jachwisunbae.support.TestClock;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockPart;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionSynchronizationManager;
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
    @Autowired
    private FeedbackCleanupService cleanup;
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
    @DisplayName("같은 회원의 동일 요청에만 기존 접수 결과를 반환한다")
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
    @DisplayName("첨부 없는 의견을 동시에 제출해도 업로드 시도 없이 한 번만 접수한다")
    void concurrentTextOnlyRequestsReceiveOnceWithoutCreatingAnUploadAttempt() throws Exception {
        var member = login();
        String id = UUID.randomUUID().toString();
        CountDownLatch start = new CountDownLatch(1);
        Callable<MvcResult> submit = () -> {
            assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
            return mvc.perform(authenticated(member, request(id, "첨부 없는 동시 제출"))).andReturn();
        };

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(submit);
            var second = executor.submit(submit);
            start.countDown();
            var firstResponse = first.get(10, TimeUnit.SECONDS).getResponse();
            var secondResponse = second.get(10, TimeUnit.SECONDS).getResponse();
            assertThat(List.of(firstResponse.getStatus(), secondResponse.getStatus())).containsExactlyInAnyOrder(201, 200);
            assertThat(firstResponse.getContentAsString()).isEqualTo(secondResponse.getContentAsString());
        }

        assertThat(jdbc.queryForObject("SELECT state FROM feedback_submissions", String.class)).isEqualTo("RECEIVED");
        assertThat(jdbc.queryForObject("SELECT received_count FROM feedback_daily_quotas", Integer.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM feedback_upload_attempts", Integer.class)).isZero();
        verifyNoInteractions(storage);
    }

    @Test
    @DisplayName("멀티파트가 아니거나 JSON 응답을 받을 수 없는 요청은 접수 전에 거절한다")
    void rejectsUnsupportedMediaTypesBeforeReception() throws Exception {
        var member = login();
        mvc.perform(post(PATH).header(HttpHeaders.AUTHORIZATION, "Bearer " + member.token())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FEEDBACK_INVALID_INPUT"))
                .andExpect(result -> assertThat(result.getHandler()).isNull());
        mvc.perform(authenticated(member, request(UUID.randomUUID().toString(), "의견")).accept(MediaType.TEXT_PLAIN))
                .andExpect(status().isNotAcceptable());

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM feedback_submissions", Integer.class)).isZero();
        verifyNoInteractions(storage);
    }

    @Test
    @DisplayName("Swagger에 요청과 첨부 형식, 접수 응답과 오류 계약을 제공한다")
    void documentsTheBoundRequestAndErrorResponse() throws Exception {
        var result = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn();
        var document = mapper.readTree(result.getResponse().getContentAsString());
        var endpoint = document.path("paths").path(PATH).path("post");
        assertThat(endpoint.path("summary").asText()).isEqualTo("사용자 의견 접수");
        assertThat(endpoint.path("security").get(0).has("bearerAuth")).isTrue();
        var multipart = endpoint.path("requestBody").path("content").path(MediaType.MULTIPART_FORM_DATA_VALUE);
        assertThat(multipart.path("schema").path("$ref").asText()).endsWith("/FeedbackSubmissionRequest");
        assertThat(multipart.path("encoding").path("feedback").path("contentType").asText())
                .isEqualTo(MediaType.APPLICATION_JSON_VALUE);
        var request = document.path("components").path("schemas").path("FeedbackSubmissionRequest").path("properties");
        assertThat(request.path("feedback").path("$ref").asText()).endsWith("/FeedbackMetadataRequest");
        assertThat(request.path("screenshots").path("items").path("format").asText()).isEqualTo("binary");

        var types = document.at("/components/schemas/FeedbackMetadataRequest/properties/type/enum");
        assertThat(mapper.treeToValue(types, String[].class))
                .containsExactlyInAnyOrder("BUG", "INCONVENIENCE", "SUGGESTION", "OTHER");

        var responses = endpoint.path("responses");
        for (String code : List.of("400", "401", "404", "429", "500")) {
            assertThat(responses.path(code).path("content").path(MediaType.APPLICATION_JSON_VALUE)
                    .path("schema").path("$ref").asText()).endsWith("/ErrorResponse");
        }
        assertThat(responses.path("429").path("headers").has(HttpHeaders.RETRY_AFTER)).isTrue();
        for (String code : List.of("200", "201")) {
            assertThat(responses.path(code).path("content").path(MediaType.APPLICATION_JSON_VALUE)
                    .path("schema").path("$ref").asText()).endsWith("/ApiResponseFeedbackReceiptResponse");
        }
    }

    @Test
    @DisplayName("숫자 본문과 중복 JSON 필드를 거절한다")
    void rejectsNumericContentAndDuplicateJsonFields() throws Exception {
        var member = login();
        String id = UUID.randomUUID().toString();
        var numeric = multipart(PATH).part(metadata("""
                {"submissionId":"%s","type":"BUG","content":123}
                """.formatted(id)));
        mvc.perform(authenticated(member, numeric))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("content"));
        var duplicate = multipart(PATH).part(metadata("""
                {"submissionId":"%s","type":"BUG","content":"첫 의견","content":"둘째 의견"}
                """.formatted(id)));
        mvc.perform(authenticated(member, duplicate))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FEEDBACK_INVALID_INPUT"));
    }

    @Test
    @DisplayName("일부 첨부 저장에 실패하면 다른 경로로 재시도하고 이전 파일만 삭제한다")
    void validatesFilesAndRetriesPartialUploadUsingNewObjectKeys() throws Exception {
        var member = login();
        byte[] first = png(2);
        byte[] second = png(3);
        mvc.perform(authenticated(member, request(UUID.randomUUID().toString(), "파일 검증", new byte[]{1, 2})))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FEEDBACK_INVALID_ATTACHMENT"))
                .andExpect(jsonPath("$.errors[0].field").value("screenshots[0]"));

        String id = UUID.randomUUID().toString();
        stubStorageKeys();
        doThrow(new IllegalStateException("민감 파일명"))
                .when(storage).upload(endsWith("/1/2"), eq("image/png"), any());
        mvc.perform(authenticated(member, request(id, "두 장 첨부", first, second)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("FEEDBACK_SUBMISSION_FAILED"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM feedback_submissions WHERE state='RECEIVED'", Integer.class))
                .isZero();
        assertThat(jdbc.queryForObject("""
                SELECT attempt.state FROM feedback_upload_attempts attempt
                JOIN feedback_submissions submission ON submission.id = attempt.feedback_id
                WHERE submission.submission_id = ?
                """, String.class, id)).isEqualTo("PURGE_PENDING");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM feedback_attachments", Integer.class)).isEqualTo(2);

        mvc.perform(authenticated(member, request(id, "두 장 첨부", first, second))).andExpect(status().isCreated());
        mvc.perform(authenticated(member, request(id, "두 장 첨부", first, second))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT received_count FROM feedback_daily_quotas", Integer.class)).isOne();
        verify(storage, times(4)).upload(anyString(), eq("image/png"), any());
        var uploaded = ArgumentCaptor.forClass(byte[].class);
        verify(storage).upload(endsWith("/2/1"), eq("image/png"), uploaded.capture());
        verify(storage).upload(endsWith("/2/2"), eq("image/png"), uploaded.capture());
        assertThat(uploaded.getAllValues())
                .extracting(bytes -> ImageIO.read(new ByteArrayInputStream(bytes)).getWidth())
                .containsExactly(2, 3);
        assertThat(jdbc.queryForList("""
                SELECT storage_key FROM feedback_attachments a
                JOIN feedback_upload_attempts t ON a.attempt_id=t.id WHERE t.state='COMMITTED'
                ORDER BY position
                """, String.class)).hasSize(2).allMatch(key -> key.contains("/2/"));

        clock.advance(Duration.ofMinutes(10));
        cleanup.processDue();

        verify(storage).delete(endsWith("/1/1"));
        verify(storage).delete(endsWith("/1/2"));
        verify(storage, times(2)).delete(anyString());
        assertThat(jdbc.queryForList("SELECT state FROM feedback_upload_attempts", String.class))
                .containsExactly("COMMITTED");
        assertThat(jdbc.queryForList("SELECT storage_key FROM feedback_attachments", String.class))
                .hasSize(2).allMatch(key -> key.contains("/2/"));
    }

    @Test
    @DisplayName("동시 업로드는 한 번만 허용하고 한국 시간 자정에 한도를 초기화한다")
    void reservesOneConcurrentAttemptAndAppliesDailyLimitAtSeoulMidnight() throws Exception {
        clock.set(Instant.parse("2026-12-28T14:59:59Z"));
        var member = login();
        String id = UUID.randomUUID().toString();
        byte[] file = png();
        stubStorageKeys();
        CountDownLatch putStarted = new CountDownLatch(1);
        CountDownLatch finishPut = new CountDownLatch(1);
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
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
                .andExpect(status().isTooManyRequests()).andExpect(header().string(HttpHeaders.RETRY_AFTER, "1"));
        mvc.perform(authenticated(member, request(id, "동시 접수", file))).andExpect(status().isOk());
        clock.advance(Duration.ofSeconds(2));
        mvc.perform(authenticated(member, request(UUID.randomUUID().toString(), "새 날짜")))
                .andExpect(status().isCreated());
        verify(storage).upload(anyString(), eq("image/png"), any());
    }

    @Test
    @DisplayName("계정 통합 시 의견과 한도를 이전하고 탈퇴 시 첨부 삭제를 예약한다")
    void transfersCompletedFeedbackAndHidesItWhenTargetMemberWithdraws() throws Exception {
        var source = login();
        var target = login();
        String id = UUID.randomUUID().toString();
        byte[] file = png();
        stubStorageKeys();
        mvc.perform(authenticated(source, request(id, "병합 전에 접수한 의견", file))).andExpect(status().isCreated());
        mvc.perform(authenticated(target, request(UUID.randomUUID().toString(), "기존 접수"))).andExpect(status().isCreated());
        transactions.executeWithoutResult(status -> {
            members.findByIdForUpdate(source.id()).orElseThrow();
            members.findByIdForUpdate(target.id()).orElseThrow();
            members.mergeOwnedData(source.id(), target.id(), LocalDateTime.now(clock));
        });
        assertThat(jdbc.queryForObject("SELECT received_count FROM feedback_daily_quotas", Integer.class)).isEqualTo(2);
        mvc.perform(authenticated(target, request(id, "병합 전에 접수한 의견", file))).andExpect(status().isOk());
        mvc.perform(delete("/api/members/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + target.token()))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM feedback_submissions
                WHERE state='HIDDEN' AND content IS NULL AND request_fingerprint IS NULL
                """, Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM feedback_upload_attempts WHERE state='PURGE_PENDING'
                """, Integer.class)).isOne();
    }

    @Test
    @DisplayName("업로드 도중 탈퇴하면 접수를 막고 임대 만료 후에 파일을 정리한다")
    void withdrawalQueuesAnInFlightAttachmentAfterItsLeaseAndPreventsReception() throws Exception {
        clock.set(Instant.parse("2026-12-28T04:00:00Z"));
        var member = login();
        String id = UUID.randomUUID().toString();
        byte[] file = png();
        stubStorageKeys();
        CountDownLatch putStarted = new CountDownLatch(1);
        CountDownLatch finishPut = new CountDownLatch(1);
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            putStarted.countDown();
            assertThat(finishPut.await(10, TimeUnit.SECONDS)).isTrue();
            return null;
        }).when(storage).upload(anyString(), eq("image/png"), any());

        try (var executor = Executors.newSingleThreadExecutor()) {
            var submission = executor.submit(() -> mvc.perform(authenticated(member, request(id, "탈퇴 중 제출", file)))
                    .andExpect(status().isUnauthorized()).andReturn());
            try {
                assertThat(putStarted.await(10, TimeUnit.SECONDS)).isTrue();
                var lease = jdbc.queryForObject("SELECT lease_until FROM feedback_upload_attempts", LocalDateTime.class);
                mvc.perform(delete("/api/members/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + member.token()))
                        .andExpect(status().isNoContent());
                assertThat(jdbc.queryForObject("""
                        SELECT cleanup_after FROM feedback_upload_attempts WHERE state='PURGE_PENDING'
                        """, LocalDateTime.class)).isEqualTo(lease.plusMinutes(10));
            } finally {
                finishPut.countDown();
            }
            submission.get(10, TimeUnit.SECONDS);
        }
        assertThat(jdbc.queryForObject("SELECT state FROM feedback_submissions", String.class)).isEqualTo("HIDDEN");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM feedback_daily_quotas", Integer.class)).isZero();
    }

    @Test
    @DisplayName("보존 기간이 지나면 본문을 지우고 첨부 삭제가 실패하면 5분 뒤 다시 처리한다")
    void retriesDeletionOfExpiredAttachments() throws Exception {
        var member = login();
        stubStorageKeys();
        mvc.perform(authenticated(member, request(UUID.randomUUID().toString(), "만료될 의견", png())))
                .andExpect(status().isCreated());
        String key = jdbc.queryForObject("SELECT storage_key FROM feedback_attachments", String.class);
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            throw new IllegalStateException("일시적인 삭제 실패");
        }).doNothing().when(storage).delete(key);

        clock.advance(Duration.ofDays(180));
        cleanup.processDue();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM feedback_submissions
                WHERE state = 'HIDDEN' AND content IS NULL AND request_fingerprint IS NULL
                """, Integer.class)).isOne();
        verify(storage, never()).delete(anyString());

        clock.advance(Duration.ofMinutes(10));
        cleanup.processDue();
        assertThat(jdbc.queryForObject("""
                SELECT cleanup_after FROM feedback_upload_attempts
                WHERE state = 'PURGE_PENDING' AND cleanup_failures = 1
                """, LocalDateTime.class)).isEqualTo(LocalDateTime.now(clock).plusMinutes(5));
        assertThat(jdbc.queryForObject("SELECT storage_key FROM feedback_attachments", String.class)).isEqualTo(key);
        clock.advance(Duration.ofMinutes(4));
        cleanup.processDue();
        verify(storage).delete(key);

        clock.advance(Duration.ofMinutes(1));
        cleanup.processDue();
        verify(storage, times(2)).delete(key);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM feedback_attachments", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM feedback_upload_attempts", Integer.class)).isZero();
    }

    private void stubStorageKeys() {
        doAnswer(call -> "feedback/" + call.getArgument(0) + "/" + call.getArgument(1) + "/" + call.getArgument(2))
                .when(storage).key(anyLong(), anyInt(), anyInt());
    }

    private Login login() throws Exception {
        var response = mvc.perform(post("/api/auth/login")).andExpect(status().isOk()).andReturn();
        var data = mapper.readTree(response.getResponse().getContentAsString()).path("data");
        return new Login(data.path("member").path("memberId").asLong(), data.path("accessToken").asText());
    }

    private MockMultipartHttpServletRequestBuilder request(final String id, final String content,
                                                           final byte[]... screenshots) throws Exception {
        var request = multipart(PATH).part(metadata(mapper.writeValueAsString(
                Map.of("submissionId", id, "type", "BUG", "content", content))));
        for (byte[] file : screenshots) {
            var screenshot = new MockPart("screenshots", "sample.png", file);
            screenshot.getHeaders().setContentType(MediaType.IMAGE_PNG);
            request.part(screenshot);
        }
        return request;
    }

    private MockPart metadata(final String json) {
        var part = new MockPart("feedback", json.getBytes(StandardCharsets.UTF_8));
        part.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        return part;
    }

    private MockMultipartHttpServletRequestBuilder authenticated(final Login member,
                                                                   final MockMultipartHttpServletRequestBuilder request) {
        request.header(HttpHeaders.AUTHORIZATION, "Bearer " + member.token());
        return request;
    }

    private byte[] png() throws Exception {
        return png(2);
    }

    private byte[] png(final int width) throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, 2, BufferedImage.TYPE_INT_ARGB), "png", bytes);
        return bytes.toByteArray();
    }

    private record Login(long id, String token) {
    }
}
