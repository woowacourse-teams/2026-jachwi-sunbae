package com.jachwisunbae.admin.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.jachwisunbae.common.exception.errorcode.ErrorCode;
import com.jachwisunbae.common.exception.server.ServiceUnavailableException;
import com.jachwisunbae.common.exception.server.UpstreamServiceException;
import java.net.SocketTimeoutException;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.stereotype.Component;

@Component
class AdminPostHogQueryClient {

    private final RestClient client;
    private final String apiKey;

    @Autowired
    AdminPostHogQueryClient(@Value("${POSTHOG_PERSONAL_API_KEY:}") String apiKey) {
        this(createClient(), apiKey);
    }

    AdminPostHogQueryClient(RestClient client, String apiKey) {
        this.client = client;
        this.apiKey = apiKey.trim();
    }

    private static RestClient createClient() {
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(15));
        return RestClient.builder().baseUrl("https://us.posthog.com").requestFactory(factory).build();
    }

    JsonNode request(String query) {
        if (apiKey.isEmpty()) {
            throw new ServiceUnavailableException(ErrorCode.ADMIN_POSTHOG_NOT_CONFIGURED, "PostHog 조회 키 미설정");
        }
        try {
            return client.post().uri("/api/projects/579863/query/")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                    .body(Map.of("query", Map.of("kind", "HogQLQuery", "query", query), "refresh", "force_blocking"))
                    .retrieve().onStatus(status -> !status.is2xxSuccessful(), (request, response) -> {
                        throw upstream(switch (response.getStatusCode().value()) {
                            case 401 -> ErrorCode.ADMIN_POSTHOG_AUTH_FAILED;
                            case 403 -> ErrorCode.ADMIN_POSTHOG_ACCESS_DENIED;
                            case 429 -> ErrorCode.ADMIN_POSTHOG_RATE_LIMITED;
                            case 408, 504 -> ErrorCode.ADMIN_POSTHOG_TIMEOUT;
                            default -> ErrorCode.ADMIN_POSTHOG_UNAVAILABLE;
                        });
                    }).body(JsonNode.class);
        } catch (ResourceAccessException exception) {
            Throwable cause = exception;
            while (cause != null) {
                if (cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException) {
                    throw upstream(ErrorCode.ADMIN_POSTHOG_TIMEOUT);
                }
                cause = cause.getCause();
            }
            throw upstream(ErrorCode.ADMIN_POSTHOG_UNAVAILABLE);
        } catch (RestClientException exception) {
            throw upstream(ErrorCode.ADMIN_POSTHOG_UNAVAILABLE);
        }
    }

    private static UpstreamServiceException upstream(ErrorCode code) {
        return new UpstreamServiceException(code, "관리자 PostHog 요청 실패: " + code.name());
    }
}
