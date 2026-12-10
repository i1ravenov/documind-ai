package ai.documind.core.persistence;

import ai.documind.common.tenant.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityTransaction;
import java.util.UUID;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Copies the current {@link TenantContext} into every new database transaction as the
 * transaction-local settings {@code app.tenant_id} and {@code app.user_id}, which the row-level
 * security policies read (V2/V3 migrations, ADR-0005).
 *
 * <p>{@code set_config(..., true)} is the function form of {@code SET LOCAL}: the values vanish at
 * commit or rollback, so they cannot leak to the next user of a pooled connection. Without a
 * context nothing is set and tenant-scoped policies match no rows (fail closed). JDBC code run
 * inside the transaction uses the same connection, so it is covered too.
 */
public class TenantAwareJpaTransactionManager extends JpaTransactionManager {

  private static final String BIND_SQL =
      "SELECT set_config('app.tenant_id', ?1, true), set_config('app.user_id', ?2, true)";

  public TenantAwareJpaTransactionManager(EntityManagerFactory emf) {
    super(emf);
  }

  @Override
  protected void doBegin(Object transaction, TransactionDefinition definition) {
    super.doBegin(transaction, definition);
    TenantContext context = TenantContext.current().orElse(null);
    if (context == null) {
      return;
    }
    var holder =
        (EntityManagerHolder)
            TransactionSynchronizationManager.getResource(obtainEntityManagerFactory());
    EntityManager em = holder.getEntityManager();
    try {
      em.createNativeQuery(BIND_SQL)
          .setParameter(1, text(context.tenantId()))
          .setParameter(2, text(context.userId()))
          .getSingleResult();
    } catch (RuntimeException e) {
      // The transaction has begun; undo it, or the connection would stay bound to this thread.
      try {
        EntityTransaction tx = em.getTransaction();
        if (tx.isActive()) {
          tx.rollback();
        }
      } finally {
        doCleanupAfterCompletion(transaction);
      }
      throw new CannotCreateTransactionException("Could not bind tenant context to transaction", e);
    }
  }

  private static String text(UUID id) {
    return id == null ? "" : id.toString();
  }
}
