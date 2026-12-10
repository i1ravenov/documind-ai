package ai.documind.common.tenant;

import java.util.Optional;
import java.util.UUID;

/**
 * Who is acting ({@code userId}) and in which tenant ({@code tenantId}) for the current request or
 * message. Bound with a {@link ScopedValue}, so it cannot leak to other requests sharing the thread
 * and needs no cleanup (ADR-0005).
 *
 * <p>Only trusted entry points bind it: the API's tenant access filter after validating membership,
 * and the worker after loading the job. The persistence layer copies it into each database
 * transaction, where PostgreSQL row-level security enforces it.
 *
 * <p>Either value may be {@code null}: a user acting outside any tenant (e.g. listing their
 * tenants) has no {@code tenantId}; background work for a tenant may have no {@code userId}.
 */
public record TenantContext(UUID tenantId, UUID userId) {

  private static final ScopedValue<TenantContext> CURRENT = ScopedValue.newInstance();

  public TenantContext {
    if (tenantId == null && userId == null) {
      throw new IllegalArgumentException("A tenant context needs a tenant, a user, or both");
    }
  }

  /** A user acting within a tenant whose membership has been validated. */
  public static TenantContext member(UUID tenantId, UUID userId) {
    return new TenantContext(
        requireNonNull(tenantId, "tenantId"), requireNonNull(userId, "userId"));
  }

  /** A user acting outside any tenant. */
  public static TenantContext user(UUID userId) {
    return new TenantContext(null, requireNonNull(userId, "userId"));
  }

  /** Background work on behalf of a tenant, without a user. */
  public static TenantContext tenant(UUID tenantId) {
    return new TenantContext(requireNonNull(tenantId, "tenantId"), null);
  }

  /** The context bound to the current scope, if any. */
  public static Optional<TenantContext> current() {
    return CURRENT.isBound() ? Optional.of(CURRENT.get()) : Optional.empty();
  }

  /** Runs {@code op} with this context bound; the previous binding (if any) is restored after. */
  public <R, X extends Throwable> R call(ScopedValue.CallableOp<? extends R, X> op) throws X {
    return ScopedValue.where(CURRENT, this).call(op);
  }

  /** Runs {@code op} with this context bound; the previous binding (if any) is restored after. */
  public void run(Runnable op) {
    ScopedValue.where(CURRENT, this).run(op);
  }

  private static UUID requireNonNull(UUID value, String name) {
    if (value == null) {
      throw new IllegalArgumentException(name + " must not be null");
    }
    return value;
  }
}
