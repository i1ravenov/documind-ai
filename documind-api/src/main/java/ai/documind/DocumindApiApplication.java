package ai.documind;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * API application role. Lives in the root package so component, entity and repository scanning
 * cover all domain modules in documind-core.
 */
@SpringBootApplication
public class DocumindApiApplication {

  public static void main(String[] args) {
    SpringApplication.run(DocumindApiApplication.class, args);
  }
}
