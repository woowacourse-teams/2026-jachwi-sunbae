package com.jachwisunbae.feedback.storage;

import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_SUBMISSION_FAILED;

import com.jachwisunbae.common.exception.server.InternalSystemException;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;

@Component
public class FeedbackStorage {

    private static final Duration CALL_TIMEOUT = Duration.ofSeconds(20);

    private final S3Client s3;
    private final String bucket;
    private final String prefix;

    public FeedbackStorage(@Qualifier("photoS3Client") final S3Client s3,
                           @Value("${photo.storage.bucket}") final String bucket,
                           @Value("${photo.storage.key-prefix:}") final String prefix) {
        this.s3 = s3;
        this.bucket = bucket;
        this.prefix = prefix.isBlank() || prefix.endsWith("/") ? prefix : prefix + "/";
    }

    public String key(final long feedbackId, final int attempt, final int position) {
        return prefix + "feedback/" + feedbackId + "/" + attempt + "/" + position;
    }

    public void upload(final String key, final String type, final byte[] bytes) {
        try {
            s3.putObject(request -> request.bucket(bucket).key(key).contentType(type)
                            .cacheControl("no-store")
                            .overrideConfiguration(options -> options.apiCallTimeout(CALL_TIMEOUT)),
                    RequestBody.fromBytes(bytes));
        } catch (SdkException exception) {
            throw new InternalSystemException(FEEDBACK_SUBMISSION_FAILED, "의견 첨부 저장에 실패했습니다.", exception);
        }
    }

    public void delete(final String key) {
        s3.deleteObject(request -> request.bucket(bucket).key(key)
                .overrideConfiguration(options -> options.apiCallTimeout(CALL_TIMEOUT)));
    }
}
