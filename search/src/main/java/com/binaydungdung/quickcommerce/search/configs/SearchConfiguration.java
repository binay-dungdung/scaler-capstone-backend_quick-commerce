package com.binaydungdung.quickcommerce.search.configs;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import com.binaydungdung.quickcommerce.catalog.api.CatalogService;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
import com.binaydungdung.quickcommerce.messaging.api.JobLease;
import com.binaydungdung.quickcommerce.search.services.DefaultProductSearchService;
import com.binaydungdung.quickcommerce.search.services.ProductIndex;
import com.binaydungdung.quickcommerce.search.services.SearchIndexBuilder;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * The Elasticsearch client itself (addresses, user, timeouts) comes from spring.elasticsearch, set up by Spring Boot.
 * It connects only when it is first used, so with the index turned off nothing talks to Elasticsearch.
 */
@Configuration
@ConditionalOnSearchEnabled
@EnableConfigurationProperties(SearchProperties.class)
public class SearchConfiguration {

    @Bean
    ProductIndex productIndex(ElasticsearchClient client, ObjectMapper objectMapper, SearchProperties properties) {
        return new ProductIndex(client, objectMapper, properties.index());
    }

    /** Checks the index on a schedule only where scheduling is turned on, which is the server. */
    @Bean(destroyMethod = "stop")
    SearchIndexBuilder searchIndexBuilder(ProductIndex index, CatalogService catalog, InventoryService inventory,
                                          JobLease jobLease, SearchProperties properties) {
        return new SearchIndexBuilder(index, catalog, inventory, jobLease, properties);
    }

    @Bean
    DefaultProductSearchService productSearchService(ProductIndex index, SearchIndexBuilder builder,
                                                     CatalogService catalog, InventoryService inventory,
                                                     SearchProperties properties, Clock clock,
                                                     MeterRegistry meters) {
        return new DefaultProductSearchService(index, builder, catalog, inventory, properties.pauseAfterFailure(),
                clock, meters);
    }
}
