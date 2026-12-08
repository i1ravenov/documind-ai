package ai.documind.core;

import static org.assertj.core.api.Assertions.assertThat;

import ai.documind.support.PostgresTestcontainersConfiguration;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** DM-001 smoke: Flyway (PostgreSQL module) migrates, pgvector >= 0.8 is available and usable. */
@Testcontainers
class FlywayPgvectorIT {

  @Container
  static final PostgreSQLContainer POSTGRES =
      new PostgreSQLContainer(PostgresTestcontainersConfiguration.PGVECTOR_IMAGE);

  @Test
  void migratesAndSupportsCosineSearch() throws Exception {
    var result =
        Flyway.configure()
            .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
            .load()
            .migrate();
    assertThat(result.success).isTrue();

    try (Connection c =
            DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Statement st = c.createStatement()) {

      ResultSet version =
          st.executeQuery("SELECT extversion FROM pg_extension WHERE extname = 'vector'");
      assertThat(version.next()).isTrue();
      String[] parts = version.getString(1).split("\\.");
      assertThat(Integer.parseInt(parts[0]) * 100 + Integer.parseInt(parts[1]))
          .as("pgvector >= 0.8 required for HNSW iterative scans")
          .isGreaterThanOrEqualTo(8);

      st.execute("CREATE TEMP TABLE v (id int, e vector(3))");
      st.execute("INSERT INTO v VALUES (1, '[1,0,0]'), (2, '[0,1,0]'), (3, '[0.9,0.1,0]')");
      st.execute("CREATE INDEX ON v USING hnsw (e vector_cosine_ops)");
      st.execute("SET hnsw.iterative_scan = relaxed_order");
      ResultSet nearest = st.executeQuery("SELECT id FROM v ORDER BY e <=> '[1,0,0]' LIMIT 2");
      assertThat(nearest.next()).isTrue();
      assertThat(nearest.getInt(1)).isEqualTo(1);
      assertThat(nearest.next()).isTrue();
      assertThat(nearest.getInt(1)).isEqualTo(3);
    }
  }
}
