package ai.documind.core.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Names of the AWS resources the application uses. Values come from environment variables ({@code
 * DOCUMIND_DOCUMENTS_BUCKET}, {@code DOCUMIND_INGESTION_QUEUE}); see application.yml.
 */
@Validated
@ConfigurationProperties("documind.aws")
public record DocumindAwsProperties(
    @NotBlank String documentsBucket, @NotBlank String ingestionQueue) {}
