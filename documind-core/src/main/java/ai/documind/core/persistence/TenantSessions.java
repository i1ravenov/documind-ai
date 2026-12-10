package ai.documind.core.persistence;

import ai.documind.common.tenant.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Re-binds the row-level-security settings inside the <em>current</em> transaction, for the few
 * operations whose tenant is only known after the transaction started (e.g. creating a tenant, or
 * checking a membership before the DM-007 access filter exists). Like {@link
 * TenantAwareJpaTransactionManager} it uses transaction-local settings, so nothing outlives the
 * transaction.
 *
 * <p>Callers are responsible for the authorization decision: the new tenant must be one the user
 * may act in (they created it, hold a valid invitation for it, or their membership is verified
 * right after binding).
 */
@Component
public class TenantSessions {

  @PersistenceContext private EntityManager em;

  public void bind(TenantContext context) {
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalStateException("Tenant context can only be bound inside a transaction");
    }
    em.createNativeQuery(
            "SELECT set_config('app.tenant_id', ?1, true), set_config('app.user_id', ?2, true)")
        .setParameter(1, context.tenantId() == null ? "" : context.tenantId().toString())
        .setParameter(2, context.userId() == null ? "" : context.userId().toString())
        .getSingleResult();
  }
}
