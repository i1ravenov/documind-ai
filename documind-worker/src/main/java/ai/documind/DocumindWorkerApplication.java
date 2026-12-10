package ai.documind;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationExcludeFilter;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

/**
 * Document processing worker role (SQS consumer). Web server exposes actuator endpoints only.
 *
 * <p>Same scanning as {@code @SpringBootApplication}, minus modules that only the API serves (auth,
 * tenant management): the worker signs no tokens and must not need the JWT signing key.
 */
@SpringBootConfiguration
@EnableAutoConfiguration
@ComponentScan(
    excludeFilters = {
      @ComponentScan.Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class),
      @ComponentScan.Filter(
          type = FilterType.CUSTOM,
          classes = AutoConfigurationExcludeFilter.class),
      @ComponentScan.Filter(
          type = FilterType.REGEX,
          pattern = {
            "ai\\.documind\\.(auth|tenant)\\..*",
            // Reads need the tenant module; writing audit events stays available to the worker.
            "ai\\.documind\\.audit\\.application\\.AuditQueryService"
          })
    })
@ConfigurationPropertiesScan
public class DocumindWorkerApplication {

  public static void main(String[] args) {
    SpringApplication.run(DocumindWorkerApplication.class, args);
  }
}
