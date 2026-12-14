package com.binaydungdung.quickcommerce.configs;

import com.binaydungdung.quickcommerce.delivery.controllers.OrderDeliveryController;
import com.binaydungdung.quickcommerce.delivery.controllers.RiderController;
import com.binaydungdung.quickcommerce.delivery.controllers.RiderLocationController;
import com.binaydungdung.quickcommerce.delivery.events.RiderLocationConsumer;
import com.binaydungdung.quickcommerce.delivery.services.RiderAssigner;
import com.binaydungdung.quickcommerce.liveupdates.controllers.OrderUpdatesController;
import com.binaydungdung.quickcommerce.liveupdates.controllers.RiderUpdatesController;
import com.binaydungdung.quickcommerce.liveupdates.controllers.StoreOrderUpdatesController;
import com.binaydungdung.quickcommerce.liveupdates.events.LiveUpdatesConsumer;
import com.binaydungdung.quickcommerce.liveupdates.services.LiveStreams;
import com.binaydungdung.quickcommerce.messaging.services.OutboxRelay;
import com.binaydungdung.quickcommerce.search.configs.SearchConfiguration;
import com.binaydungdung.quickcommerce.search.controllers.ProductSearchController;
import com.binaydungdung.quickcommerce.search.events.SearchIndexConsumer;
import com.binaydungdung.quickcommerce.support.ServerTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The main server as it runs next to the search and tracking servers: SEARCH_ENABLED and TRACKING_ENABLED are false,
 * so search and live tracking, the live update streams with it, are left to those servers, and everything else stays,
 * including the outbox relay that feeds them and the parts of deliveries that change orders.
 */
@TestPropertySource(properties = {"search.enabled=false", "delivery.tracking.enabled=false"})
class SplitServersApiTest extends ServerTestBase {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ApplicationContext context;

    @Test
    void contextWhenSearchAndTrackingAreOffShouldLeaveThemOut() {
        assertThat(context.getBeansOfType(SearchConfiguration.class)).isEmpty();
        assertThat(context.getBeansOfType(ProductSearchController.class)).isEmpty();
        assertThat(context.getBeansOfType(SearchIndexConsumer.class)).isEmpty();
        assertThat(context.getBeansOfType(RiderLocationController.class)).isEmpty();
        assertThat(context.getBeansOfType(OrderDeliveryController.class)).isEmpty();
        assertThat(context.getBeansOfType(RiderLocationConsumer.class)).isEmpty();
        assertThat(context.getBeansOfType(LiveStreams.class)).isEmpty();
        assertThat(context.getBeansOfType(LiveUpdatesConsumer.class)).isEmpty();
        assertThat(context.getBeansOfType(OrderUpdatesController.class)).isEmpty();
        assertThat(context.getBeansOfType(RiderUpdatesController.class)).isEmpty();
        assertThat(context.getBeansOfType(StoreOrderUpdatesController.class)).isEmpty();
    }

    @Test
    void contextWhenSearchAndTrackingAreOffShouldKeepTheRest() {
        assertThat(context.getBeansOfType(OutboxRelay.class)).hasSize(1);
        assertThat(context.getBeansOfType(RiderController.class)).hasSize(1);
        assertThat(context.getBeansOfType(RiderAssigner.class)).hasSize(1);
    }

    @Test
    void trackingPathsWhenOffShouldReturn404() throws Exception {
        mockMvc.perform(post(RiderLocationController.PATH).with(user(UUID.randomUUID().toString()).roles("RIDER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"latitude": 12.9716, "longitude": 77.5946}"""))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(OrderDeliveryController.PATH, UUID.randomUUID())
                        .with(user(UUID.randomUUID().toString()).roles("CUSTOMER")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(OrderUpdatesController.PATH, UUID.randomUUID())
                        .with(user(UUID.randomUUID().toString()).roles("CUSTOMER")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(RiderUpdatesController.PATH).with(user(UUID.randomUUID().toString()).roles("RIDER")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(StoreOrderUpdatesController.PATH).param("storeId", UUID.randomUUID().toString())
                        .with(PLATFORM_ADMIN))
                .andExpect(status().isNotFound());
    }
}
