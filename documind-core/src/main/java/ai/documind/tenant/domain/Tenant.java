package ai.documind.tenant.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A customer organization; the unit of data isolation (ADR-0005). */
@Entity
@Table(name = "tenant")
public class Tenant {

  public static final String SLUG_PATTERN = "^[a-z0-9-]{3,48}$";

  @Id private UUID id;

  @Column(nullable = false)
  private String name;

  @Column(nullable = false, unique = true, updatable = false)
  private String slug;

  @Column(nullable = false)
  private String status;

  @Column(nullable = false)
  private String plan;

  @Column(nullable = false, updatable = false)
  private UUID createdBy;

  @Column(nullable = false, updatable = false)
  private Instant createdAt;

  protected Tenant() {}

  public static Tenant create(UUID id, String name, String slug, UUID createdBy, Instant now) {
    var tenant = new Tenant();
    tenant.id = id;
    tenant.name = name;
    tenant.slug = slug;
    tenant.status = "ACTIVE";
    tenant.plan = "FREE";
    tenant.createdBy = createdBy;
    tenant.createdAt = now;
    return tenant;
  }

  public void rename(String newName) {
    this.name = newName;
  }

  public boolean isActive() {
    return "ACTIVE".equals(status);
  }

  public UUID id() {
    return id;
  }

  public String name() {
    return name;
  }

  public String slug() {
    return slug;
  }

  public Instant createdAt() {
    return createdAt;
  }
}
