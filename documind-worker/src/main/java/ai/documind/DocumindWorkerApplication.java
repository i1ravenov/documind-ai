package ai.documind;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Document processing worker role (SQS consumer). Web server exposes actuator endpoints only. */
@SpringBootApplication
public class DocumindWorkerApplication {

  public static void main(String[] args) {
    SpringApplication.run(DocumindWorkerApplication.class, args);
  }
}
