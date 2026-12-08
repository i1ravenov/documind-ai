package ai.documind.worker;

import static org.assertj.core.api.Assertions.assertThat;

import ai.documind.support.PostgresTestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import software.amazon.awssdk.services.sqs.SqsAsyncClient;

/** DM-001 smoke: the worker role starts with embeddings + SQS/S3 and exposes health. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(PostgresTestcontainersConfiguration.class)
class WorkerApplicationIT {

  @Autowired MockMvcTester mvc;
  @Autowired ApplicationContext context;

  @Test
  void healthIsUp() {
    assertThat(mvc.get().uri("/actuator/health"))
        .hasStatusOk()
        .bodyJson()
        .extractingPath("$.status")
        .isEqualTo("UP");
  }

  @Test
  void hasEmbeddingsButNoChatModel() {
    assertThat(context.getBeansOfType(EmbeddingModel.class)).hasSize(1);
    assertThat(context.getBeansOfType(ChatModel.class)).isEmpty();
    assertThat(context.getBeansOfType(SqsAsyncClient.class)).hasSize(1);
  }
}
