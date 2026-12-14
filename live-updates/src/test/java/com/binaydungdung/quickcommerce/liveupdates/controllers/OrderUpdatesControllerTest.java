package com.binaydungdung.quickcommerce.liveupdates.controllers;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryTracking;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryTrackingService;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.liveupdates.services.LiveStreams;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.ordering.api.OrderProgress;
import com.binaydungdung.quickcommerce.ordering.api.OrderProgressService;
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
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Optional;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.BINAY;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.ORDER;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.RIDER;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.delivery;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.deliveryChanged;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.location;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.orderChanged;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.pickedUpAt;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.progress;
import static com.binaydungdung.quickcommerce.liveupdates.controllers.TestStreams.caller;
import static com.binaydungdung.quickcommerce.liveupdates.controllers.TestStreams.received;
import static com.binaydungdung.quickcommerce.messaging.testing.Eventually.eventually;
import static com.binaydungdung.quickcommerce.ordering.api.OrderStatus.CANCELLED;
import static com.binaydungdung.quickcommerce.ordering.api.OrderStatus.CONFIRMED;
import static com.binaydungdung.quickcommerce.ordering.api.OrderStatus.DELIVERED;
import static com.binaydungdung.quickcommerce.ordering.api.OrderStatus.OUT_FOR_DELIVERY;
import static com.binaydungdung.quickcommerce.ordering.api.OrderStatus.PACKED;
import static com.binaydungdung.quickcommerce.ordering.api.OrderStatus.PICKING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(OrderUpdatesController.class)
@AutoConfigureMockMvc(addFilters = false, print = MockMvcPrint.NONE)
@Import({TestStreams.class, ApiExceptionHandler.class})
class OrderUpdatesControllerTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private LiveStreams streams;
    @MockitoBean
    private OrderProgressService orders;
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
        when(orders.findProgress(new OrderId(ORDER))).thenReturn(Optional.of(progress(CONFIRMED, PICKING)));
    }

    @Test
    void orderUpdatesShouldStartWithSnapshotThenSendEachChange() throws Exception {
        MvcResult result = mockMvc.perform(get(OrderUpdatesController.PATH, ORDER).principal(caller(BINAY))
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(request().asyncStarted())
                .andExpect(status().isOk())
                .andReturn();

        eventually(() -> assertThat(received(result))
                .startsWith("retry:")
                .contains("event:order\nid:2.0\ndata:{\"orderId\":\"" + ORDER + "\",\"status\":\"PICKING\""));
        // Spring MVC sends a stream's headers with its first write
        assertThat(result.getResponse().getHeader("X-Accel-Buffering")).isEqualTo("no");
        assertThat(result.getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
        streams.publish(LiveStreams.orderKey(ORDER), orderChanged(CONFIRMED, PICKING, PACKED));
        streams.publish(LiveStreams.orderKey(ORDER), deliveryChanged(DeliveryStatus.WAITING_FOR_RIDER, null, null, 0));

        eventually(() -> assertThat(received(result))
                .contains("event:order\nid:3.0\ndata:{\"orderId\":\"" + ORDER + "\",\"status\":\"PACKED\"")
                .contains("event:delivery\nid:3.1\ndata:{\"orderId\":\"" + ORDER
                        + "\",\"status\":\"WAITING_FOR_RIDER\""));
        assertThat(received(result)).doesNotContain("riderId");
        assertThat(result.getResponse().getContentType()).startsWith(MediaType.TEXT_EVENT_STREAM_VALUE);
    }

    @Test
    void orderUpdatesWhenRiderIsOnTheWayShouldSendWhereTheyAre() throws Exception {
        when(orders.findProgress(new OrderId(ORDER)))
                .thenReturn(Optional.of(progress(CONFIRMED, PICKING, PACKED, OUT_FOR_DELIVERY)));
        when(deliveries.trackDelivery(new AccountId(BINAY), new OrderId(ORDER))).thenReturn(Optional.of(
                new DeliveryTracking(delivery(DeliveryStatus.PICKED_UP, RIDER, 2), null, null)));
        MvcResult result = mockMvc.perform(get(OrderUpdatesController.PATH, ORDER).principal(caller(BINAY)))
                .andExpect(request().asyncStarted())
                .andReturn();
        eventually(() -> assertThat(received(result)).contains("event:delivery"));

        streams.publish(LiveStreams.orderKey(ORDER), location(RIDER, 12.9541, 77.6312, pickedUpAt().plusSeconds(20)));

        eventually(() -> assertThat(received(result)).contains(
                "event:rider-location\nid:4.3\ndata:{\"latitude\":12.9541,\"longitude\":77.6312,"
                        + "\"recordedAt\":\"2026-12-13T04:35:20Z\"}"));
    }

    @Test
    void orderUpdatesWhenOrderEndsShouldSendEndAndClose() throws Exception {
        when(orders.findProgress(new OrderId(ORDER))).thenReturn(Optional.of(progress(CONFIRMED, CANCELLED)));

        MvcResult result = mockMvc.perform(get(OrderUpdatesController.PATH, ORDER).principal(caller(BINAY)))
                .andExpect(request().asyncStarted())
                .andReturn();

        eventually(() -> assertThat(received(result))
                .contains("event:end\nid:2.0\ndata:{\"status\":\"CANCELLED\"}"));
        eventually(() -> assertThat(streams.openStreams()).isZero());
    }

    @Test
    void orderUpdatesWhenClientSawTheEndShouldReturn204() throws Exception {
        when(orders.findProgress(new OrderId(ORDER))).thenReturn(Optional.of(progress(CONFIRMED, CANCELLED)));

        mockMvc.perform(get(OrderUpdatesController.PATH, ORDER).principal(caller(BINAY))
                        .header("Last-Event-ID", "2.0"))
                .andExpect(status().isNoContent());
        mockMvc.perform(get(OrderUpdatesController.PATH, ORDER).principal(caller(BINAY))
                        .header("Last-Event-ID", "1.0"))
                .andExpect(request().asyncStarted());
        assertThat(streams.openStreams()).isLessThanOrEqualTo(1);
    }

    @Test
    void orderUpdatesWhenFinishedOrderIsDeliveredShouldReturn204OnlyOnceDeliveryIsSeen() throws Exception {
        when(orders.findProgress(new OrderId(ORDER))).thenReturn(Optional.of(
                progress(CONFIRMED, PICKING, PACKED, OUT_FOR_DELIVERY, DELIVERED)));
        when(deliveries.trackDelivery(new AccountId(BINAY), new OrderId(ORDER))).thenReturn(Optional.of(
                new DeliveryTracking(delivery(DeliveryStatus.DELIVERED, RIDER, 3), null, null)));

        mockMvc.perform(get(OrderUpdatesController.PATH, ORDER).principal(caller(BINAY))
                        .header("Last-Event-ID", "5.4"))
                .andExpect(status().isNoContent());
    }

    @Test
    void orderUpdatesWhenOrderIsSomeoneElsesShouldReturn404() throws Exception {
        mockMvc.perform(get(OrderUpdatesController.PATH, ORDER).principal(caller(UUID.randomUUID()))
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
        mockMvc.perform(get(OrderUpdatesController.PATH, UUID.randomUUID()).principal(caller(BINAY)))
                .andExpect(status().isNotFound());

        assertThat(streams.openStreams()).isZero();
    }

    @Test
    void orderUpdatesWhenCallerHasTooManyStreamsShouldReturn429() throws Exception {
        UUID customer = UUID.randomUUID();
        OrderProgress order = progress(CONFIRMED);
        when(orders.findProgress(new OrderId(ORDER))).thenReturn(Optional.of(new OrderProgress(order.orderId(),
                new AccountId(customer), order.storeId(), order.status(), order.placedAt(), order.promisedBy(),
                order.history())));
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(get(OrderUpdatesController.PATH, ORDER).principal(caller(customer)))
                    .andExpect(request().asyncStarted());
        }

        mockMvc.perform(get(OrderUpdatesController.PATH, ORDER).principal(caller(customer))
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "5"))
                .andExpect(jsonPath("$.code").value("TOO_MANY_STREAMS"));
    }

    @Test
    void orderUpdatesWhenConsumerIsNotReadyShouldReturn503() throws Exception {
        streams.updatesStopped();

        mockMvc.perform(get(OrderUpdatesController.PATH, ORDER).principal(caller(BINAY)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "5"))
                .andExpect(jsonPath("$.code").value("LIVE_UPDATES_NOT_READY"));
    }
}
