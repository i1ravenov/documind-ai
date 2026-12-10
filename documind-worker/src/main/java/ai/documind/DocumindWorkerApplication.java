package ai.documind;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/** Document processing worker role (SQS consumer). Web server exposes actuator endpoints only. */
@SpringBootApplication
@ConfigurationPropertiesScan
public class DocumindWorkerApplication {

  public static void main(String[] args) {
    SpringApplication.run(DocumindWorkerApplication.class, args);
  }
}
