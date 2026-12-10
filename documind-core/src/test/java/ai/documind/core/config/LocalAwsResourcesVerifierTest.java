package ai.documind.core.config;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadBucketResponse;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.sqs.SqsAsyncClient;
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesRequest;
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesResponse;
import software.amazon.awssdk.services.sqs.model.GetQueueUrlResponse;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;

class LocalAwsResourcesVerifierTest {

  private final S3Client s3 = mock(S3Client.class);
  private final SqsAsyncClient sqs = mock(SqsAsyncClient.class);
  private final LocalAwsResourcesVerifier verifier =
      new LocalAwsResourcesVerifier(
          s3, sqs, new DocumindAwsProperties("documind-documents-local", "documind-ingestion"));

  @BeforeEach
  @SuppressWarnings("unchecked")
  void queueExists() {
    when(s3.headBucket(any(Consumer.class))).thenReturn(HeadBucketResponse.builder().build());
    when(sqs.getQueueUrl(any(Consumer.class)))
        .thenReturn(
            CompletableFuture.completedFuture(
                GetQueueUrlResponse.builder().queueUrl("http://localhost:4566/q").build()));
  }

  @Test
  void passesWhenBucketAndQueueWithDlqExist() {
    givenQueueAttributes(Map.of(QueueAttributeName.REDRIVE_POLICY, "{...}"));
    assertThatCode(() -> verifier.run(null)).doesNotThrowAnyException();
  }

  @Test
  @SuppressWarnings("unchecked")
  void failsWithHintWhenBucketIsMissing() {
    when(s3.headBucket(any(Consumer.class)))
        .thenThrow(NoSuchBucketException.builder().message("missing").build());
    assertThatThrownBy(() -> verifier.run(null))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("docker compose up");
  }

  @Test
  void failsWhenQueueHasNoDeadLetterQueue() {
    givenQueueAttributes(Map.of());
    assertThatThrownBy(() -> verifier.run(null))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("no dead-letter queue");
  }

  private void givenQueueAttributes(Map<QueueAttributeName, String> attributes) {
    when(sqs.getQueueAttributes(any(GetQueueAttributesRequest.class)))
        .thenReturn(
            CompletableFuture.completedFuture(
                GetQueueAttributesResponse.builder().attributes(attributes).build()));
  }
}
