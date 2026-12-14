package com.binaydungdung.quickcommerce.liveupdates.controllers;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.liveupdates.services.LiveStreams;
import com.binaydungdung.quickcommerce.shared.web.ApiExceptionHandler;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreAccessService;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreStaff;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.ORDER;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.RIDER;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.STORE;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.deliveryChanged;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.orderChanged;
import static com.binaydungdung.quickcommerce.liveupdates.controllers.TestStreams.caller;
import static com.binaydungdung.quickcommerce.liveupdates.controllers.TestStreams.received;
import static com.binaydungdung.quickcommerce.messaging.testing.Eventually.eventually;
import static com.binaydungdung.quickcommerce.ordering.api.OrderStatus.CONFIRMED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(StoreOrderUpdatesController.class)
@AutoConfigureMockMvc(addFilters = false, print = MockMvcPrint.NONE)
@Import({TestStreams.class, ApiExceptionHandler.class})
class StoreOrderUpdatesControllerTest {

    private static final UUID OPERATOR = UUID.fromString("4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private LiveStreams streams;
    @MockitoBean
    private StoreAccessService storeAccess;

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
    void storeOrderUpdatesShouldSendOrdersAndDeliveriesOfTheStore() throws Exception {
        when(storeAccess.runsStore(new StoreStaff(new AccountId(OPERATOR), false), new StoreId(STORE)))
                .thenReturn(true);

        MvcResult result = mockMvc.perform(get(StoreOrderUpdatesController.PATH).principal(caller(OPERATOR))
                        .param("storeId", STORE.toString()))
                .andExpect(request().asyncStarted())
                .andReturn();
        eventually(() -> assertThat(received(result)).startsWith("retry:"));
        streams.publish(LiveStreams.storeKey(STORE), orderChanged(CONFIRMED));
        streams.publish(LiveStreams.storeKey(STORE), deliveryChanged(DeliveryStatus.ASSIGNED, RIDER, null, 1));

        eventually(() -> assertThat(received(result))
                .contains("event:order\ndata:{\"orderId\":\"" + ORDER + "\",\"status\":\"CONFIRMED\"")
                .contains("event:delivery\ndata:{\"orderId\":\"" + ORDER + "\",\"status\":\"ASSIGNED\",\"riderId\":\""
                        + RIDER + "\""));
    }

    @Test
    void storeOrderUpdatesWhenCallerDoesNotRunStoreShouldReturn403() throws Exception {
        when(storeAccess.runsStore(any(), any())).thenReturn(false);

        mockMvc.perform(get(StoreOrderUpdatesController.PATH).principal(caller(OPERATOR))
                        .param("storeId", STORE.toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORE_NOT_RUN_BY_CALLER"));
        assertThat(streams.openStreams()).isZero();
    }

    @Test
    void storeOrderUpdatesWhenStoreIsMissingShouldReturn400() throws Exception {
        mockMvc.perform(get(StoreOrderUpdatesController.PATH).principal(caller(OPERATOR)))
                .andExpect(status().isBadRequest());
    }
}
