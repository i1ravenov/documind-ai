package ai.documind.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Shared PostgreSQL + pgvector container for Spring Boot integration tests in all modules.
 *
 * <p>Mirrors production credentials: Flyway migrates as the container superuser (schema owner),
 * while the application datasource connects as {@code documind_app}, which is subject to row-level
 * security. Using the superuser for the app would silently bypass RLS in every test.
 */
@TestConfiguration(proxyBeanMethods = false)
public class PostgresTestcontainersConfiguration {

  public static final DockerImageName PGVECTOR_IMAGE =
      DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres");

  public static final String APP_USER = "documind_app";
  public static final String APP_PASSWORD = "documind_app";

  @Bean
  PostgreSQLContainer postgresContainer() {
    return new PostgreSQLContainer(PGVECTOR_IMAGE).withInitScript("db/test-roles.sql");
  }

  @Bean
  DynamicPropertyRegistrar postgresProperties(PostgreSQLContainer postgres) {
    return registry -> {
      registry.add("spring.datasource.url", postgres::getJdbcUrl);
      registry.add("spring.datasource.username", () -> APP_USER);
      registry.add("spring.datasource.password", () -> APP_PASSWORD);
      registry.add("spring.flyway.user", postgres::getUsername);
      registry.add("spring.flyway.password", postgres::getPassword);
    };
  }
}
