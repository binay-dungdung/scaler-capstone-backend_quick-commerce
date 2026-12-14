package com.binaydungdung.quickcommerce.liveupdates.controllers;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryTrackingService;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.liveupdates.services.LiveStreams;
import com.binaydungdung.quickcommerce.shared.web.ApiExceptionHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Optional;

import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.ORDER;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.RIDER;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.STORE;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.delivery;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.deliveryChanged;
import static com.binaydungdung.quickcommerce.liveupdates.controllers.TestStreams.caller;
import static com.binaydungdung.quickcommerce.liveupdates.controllers.TestStreams.received;
import static com.binaydungdung.quickcommerce.messaging.testing.Eventually.eventually;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(RiderUpdatesController.class)
@AutoConfigureMockMvc(addFilters = false, print = MockMvcPrint.NONE)
@Import({TestStreams.class, ApiExceptionHandler.class})
class RiderUpdatesControllerTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private LiveStreams streams;
    @MockitoBean
    private DeliveryTrackingService deliveries;

    /** Streams that a test left open are ended, so each test starts with none. */
    @AfterEach
    void endStreams() {
        streams.stop();
        streams.start();
    }

    @BeforeEach
    void setUp() {
        streams.updatesFlowing();
    }

    @Test
    void riderUpdatesWhenRiderHasNoOrderShouldSendNoneThenEachNewOrder() throws Exception {
        MvcResult result = mockMvc.perform(get(RiderUpdatesController.PATH).principal(caller(RIDER)))
                .andExpect(request().asyncStarted())
                .andReturn();
        eventually(() -> assertThat(received(result)).contains("event:current-delivery\ndata:{\"delivery\":null}"));
        assertThat(result.getResponse().getHeader("X-Accel-Buffering")).isEqualTo("no");

        streams.publish(LiveStreams.riderKey(RIDER), deliveryChanged(DeliveryStatus.ASSIGNED, RIDER, null, 1));

        eventually(() -> assertThat(received(result)).contains("event:current-delivery\ndata:{\"delivery\":{"
                + "\"orderId\":\"" + ORDER + "\",\"storeId\":\"" + STORE + "\",\"status\":\"ASSIGNED\""));
    }

    @Test
    void riderUpdatesWhenRiderHasOrderShouldStartWithIt() throws Exception {
        when(deliveries.findRiderDelivery(new AccountId(RIDER)))
                .thenReturn(Optional.of(delivery(DeliveryStatus.PICKED_UP, RIDER, 2)));

        MvcResult result = mockMvc.perform(get(RiderUpdatesController.PATH).principal(caller(RIDER)))
                .andExpect(request().asyncStarted())
                .andReturn();

        eventually(() -> assertThat(received(result)).contains("\"status\":\"PICKED_UP\""));
        streams.publish(LiveStreams.riderKey(RIDER), deliveryChanged(DeliveryStatus.DELIVERED, RIDER, null, 3));
        eventually(() -> assertThat(received(result)).contains("data:{\"delivery\":null}"));
    }

    @Test
    void riderUpdatesWhenConsumerIsNotReadyShouldReturn503() throws Exception {
        streams.updatesStopped();

        mockMvc.perform(get(RiderUpdatesController.PATH).principal(caller(RIDER)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "5"))
                .andExpect(jsonPath("$.code").value("LIVE_UPDATES_NOT_READY"));
    }
}
