package ai.documind.tenant.application;

import ai.documind.tenant.domain.TenantRole;
import ai.documind.tenant.infrastructure.MembershipRepository;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * "Is this user a member of this tenant, and with which role?" — asked on every tenant-scoped
 * request (DM-007), so answers are cached for {@value #TTL_SECONDS} seconds.
 *
 * <p>Only memberships are cached, never "not a member": a user who just joined must not be locked
 * out, and probing random tenant IDs cannot fill the cache. Changes evict the entry after commit,
 * so a removed member loses access on their next request. With several API instances, other
 * instances may keep a stale entry for up to the TTL; the services' own database check still
 * applies there.
 */
@Service
public class MembershipLookup {

  static final long TTL_SECONDS = 30;

  record Key(UUID tenantId, UUID userId) {}

  private final MembershipRepository memberships;
  private final TransactionTemplate readOnly;
  private final Cache<Key, TenantRole> cache =
      Caffeine.newBuilder()
          .maximumSize(10_000)
          .expireAfterWrite(Duration.ofSeconds(TTL_SECONDS))
          .build();

  MembershipLookup(
      MembershipRepository memberships, PlatformTransactionManager transactionManager) {
    this.memberships = memberships;
    this.readOnly = new TransactionTemplate(transactionManager);
    this.readOnly.setReadOnly(true);
  }

  /** Must run with the user bound as {@code TenantContext} (row-level security). */
  public Optional<TenantRole> roleOf(UUID tenantId, UUID userId) {
    var key = new Key(tenantId, userId);
    TenantRole cached = cache.getIfPresent(key);
    if (cached != null) {
      return Optional.of(cached);
    }
    Optional<TenantRole> role = readOnly.execute(s -> memberships.findActiveRole(tenantId, userId));
    role.ifPresent(r -> cache.put(key, r));
    return role;
  }

  /**
   * Forgets the cached role once the current transaction commits (immediately if there is none).
   * Evicting before commit would let a concurrent request re-cache the old role.
   */
  public void evictAfterCommit(UUID tenantId, UUID userId) {
    var key = new Key(tenantId, userId);
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              cache.invalidate(key);
            }
          });
    } else {
      cache.invalidate(key);
    }
  }
}
