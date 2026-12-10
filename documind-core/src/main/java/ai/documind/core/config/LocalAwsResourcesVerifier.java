package ai.documind.core.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.sqs.SqsAsyncClient;
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesRequest;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;

/**
 * Local-profile fail-fast check: the emulated AWS resources created by {@code docker compose up}
 * (docker/moto/bootstrap.sh) must exist. Gives a clear message instead of failures on first use.
 * Never active outside the {@code local} profile.
 */
@Component
@Profile("local")
class LocalAwsResourcesVerifier implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(LocalAwsResourcesVerifier.class);
  private static final String HINT = "Start the local environment with: docker compose up -d";

  private final S3Client s3;
  private final SqsAsyncClient sqs;
  private final DocumindAwsProperties properties;

  LocalAwsResourcesVerifier(S3Client s3, SqsAsyncClient sqs, DocumindAwsProperties properties) {
    this.s3 = s3;
    this.sqs = sqs;
    this.properties = properties;
  }

  @Override
  public void run(ApplicationArguments args) {
    String bucket = properties.documentsBucket();
    String queue = properties.ingestionQueue();
    try {
      s3.headBucket(b -> b.bucket(bucket));
      String queueUrl = sqs.getQueueUrl(r -> r.queueName(queue)).join().queueUrl();
      var attributes =
          sqs.getQueueAttributes(
                  GetQueueAttributesRequest.builder()
                      .queueUrl(queueUrl)
                      .attributeNames(QueueAttributeName.REDRIVE_POLICY)
                      .build())
              .join()
              .attributes();
      if (!attributes.containsKey(QueueAttributeName.REDRIVE_POLICY)) {
        throw new IllegalStateException(
            "Queue '" + queue + "' has no dead-letter queue configured. " + HINT);
      }
      log.info("Local AWS resources OK: bucket={}, queue={} (with DLQ)", bucket, queue);
    } catch (SdkException | java.util.concurrent.CompletionException e) {
      throw new IllegalStateException(
          "Local AWS resources not reachable (bucket='"
              + bucket
              + "', queue='"
              + queue
              + "'). "
              + HINT,
          e);
    }
  }
}
