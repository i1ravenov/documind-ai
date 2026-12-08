package ai.documind.api;

import static org.assertj.core.api.Assertions.assertThat;

import ai.documind.support.PostgresTestcontainersConfiguration;
import io.awspring.cloud.sqs.operations.SqsTemplate;
import org.junit.jupiter.api.Test;
import org.springframework.ai.bedrock.converse.BedrockProxyChatModel;
import org.springframework.ai.bedrock.titan.BedrockTitanEmbeddingModel;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * DM-001 smoke: the API role starts on Java 25 with the full dependency set (Spring AI Bedrock,
 * Spring Cloud AWS, springdoc, Resilience4j, Flyway, security) without contacting AWS.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(PostgresTestcontainersConfiguration.class)
class ApiApplicationIT {

  @Autowired MockMvcTester mvc;
  @Autowired ApplicationContext context;
  @Autowired JdbcTemplate jdbc;

  @Test
  void runsOnJava25() {
    assertThat(Runtime.version().feature()).isGreaterThanOrEqualTo(25);
  }

  @Test
  void healthIsUp() {
    assertThat(mvc.get().uri("/actuator/health"))
        .hasStatusOk()
        .bodyJson()
        .extractingPath("$.status")
        .isEqualTo("UP");
  }

  @Test
  void openApiDocumentIsGenerated() {
    assertThat(mvc.get().uri("/v3/api-docs"))
        .hasStatusOk()
        .bodyJson()
        .extractingPath("$.openapi")
        .asString()
        .startsWith("3.");
  }

  @Test
  void everythingElseIsDeniedUntilAuthenticationExists() {
    assertThat(mvc.get().uri("/api/v1/tenants")).hasStatus4xxClientError();
  }

  @Test
  void flywayAppliedBaselineMigration() {
    Integer extensions =
        jdbc.queryForObject(
            "SELECT count(*) FROM pg_extension WHERE extname IN ('vector','citext')",
            Integer.class);
    assertThat(extensions).isEqualTo(2);
  }

  @Test
  void bedrockAndAwsClientsAreConfiguredWithoutCallingAws() {
    // Exactly one of each: Titan and Cohere embedding auto-configs both match when unset.
    assertThat(context.getBeansOfType(EmbeddingModel.class)).hasSize(1);
    assertThat(context.getBeansOfType(ChatModel.class)).hasSize(1);
    assertThat(context.getBean(EmbeddingModel.class))
        .isInstanceOf(BedrockTitanEmbeddingModel.class);
    assertThat(context.getBean(ChatModel.class)).isInstanceOf(BedrockProxyChatModel.class);
    assertThat(context.getBeansOfType(SqsTemplate.class)).hasSize(1);
    assertThat(context.getBeansOfType(S3Client.class)).hasSize(1);
  }
}
