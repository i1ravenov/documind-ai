package ai.documind.core.persistence;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.transaction.autoconfigure.TransactionManagerCustomizers;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

/** Replaces Spring Boot's default JPA transaction manager with the tenant-aware one. */
@Configuration(proxyBeanMethods = false)
class PersistenceConfig {

  @Bean
  PlatformTransactionManager transactionManager(
      EntityManagerFactory emf, ObjectProvider<TransactionManagerCustomizers> customizers) {
    var transactionManager = new TenantAwareJpaTransactionManager(emf);
    customizers.ifAvailable(c -> c.customize(transactionManager));
    return transactionManager;
  }
}
