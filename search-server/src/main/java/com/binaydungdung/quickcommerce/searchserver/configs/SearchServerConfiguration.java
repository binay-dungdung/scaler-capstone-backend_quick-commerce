package com.binaydungdung.quickcommerce.searchserver.configs;

import com.binaydungdung.quickcommerce.catalog.models.Product;
import com.binaydungdung.quickcommerce.catalog.repositories.ProductRepository;
import com.binaydungdung.quickcommerce.catalog.services.DefaultCatalogService;
import com.binaydungdung.quickcommerce.identity.login.models.Session;
import com.binaydungdung.quickcommerce.identity.login.repositories.SessionRepository;
import com.binaydungdung.quickcommerce.identity.token.configs.TokenCheckConfiguration;
import com.binaydungdung.quickcommerce.inventory.configs.InventoryProperties;
import com.binaydungdung.quickcommerce.inventory.models.Stock;
import com.binaydungdung.quickcommerce.inventory.repositories.StockRepository;
import com.binaydungdung.quickcommerce.inventory.services.DefaultInventoryService;
import com.binaydungdung.quickcommerce.messaging.configs.MessagingConfiguration;
import com.binaydungdung.quickcommerce.messaging.models.OutboxEvent;
import com.binaydungdung.quickcommerce.messaging.repositories.OutboxEventRepository;
import com.binaydungdung.quickcommerce.search.configs.SearchConfiguration;
import com.binaydungdung.quickcommerce.search.controllers.AdminSearchController;
import com.binaydungdung.quickcommerce.search.controllers.ProductSearchController;
import com.binaydungdung.quickcommerce.search.events.SearchIndexConsumer;
import com.binaydungdung.quickcommerce.shared.logging.RequestLogFilter;
import com.binaydungdung.quickcommerce.shared.logging.UserLogFilter;
import com.binaydungdung.quickcommerce.shared.web.ApiCorsConfiguration;
import com.binaydungdung.quickcommerce.shared.web.ApiExceptionHandler;
import com.binaydungdung.quickcommerce.storenetwork.models.DarkStore;
import com.binaydungdung.quickcommerce.storenetwork.repositories.DarkStoreRepository;
import com.binaydungdung.quickcommerce.storenetwork.services.DefaultStoreNetworkService;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;

/**
 * Everything the search server runs, by name. The search module itself: its endpoints, its consumer group and the
 * index check and rebuild. The catalog, inventory and store services, which search reads products, stock and stores
 * through when it rebuilds the index or falls back to the database; their endpoints and jobs stay on the main
 * server. Messaging without the outbox jobs, and the access token check against the identity server's key set.
 *
 * <p>It reads the main server's database and never changes its tables, so it does not migrate them; Hibernate checks
 * at startup that the tables it reads look as it expects. The main server must be deployed first.
 */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(InventoryProperties.class)
@EntityScan(basePackageClasses = {Product.class, Stock.class, DarkStore.class, OutboxEvent.class, Session.class})
@EnableJpaRepositories(basePackageClasses = {ProductRepository.class, StockRepository.class, DarkStoreRepository.class,
        OutboxEventRepository.class, SessionRepository.class})
@Import({
        SearchConfiguration.class,
        ProductSearchController.class,
        AdminSearchController.class,
        SearchIndexConsumer.class,
        DefaultCatalogService.class,
        DefaultInventoryService.class,
        DefaultStoreNetworkService.class,
        MessagingConfiguration.class,
        TokenCheckConfiguration.class,
        ApiExceptionHandler.class,
        ApiCorsConfiguration.class,
        RequestLogFilter.class,
        UserLogFilter.class
})
public class SearchServerConfiguration {

    /** The only source of "now" in the server. Tests replace it with a fixed clock. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
