package com.binaydungdung.quickcommerce.liveupdates;

import com.binaydungdung.quickcommerce.liveupdates.services.LiveStreams;
import com.binaydungdung.quickcommerce.support.ServerTestBase;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.io.UnsupportedEncodingException;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static com.binaydungdung.quickcommerce.messaging.testing.Eventually.eventually;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The live update streams through the whole app: the order, delivery and location events go through Kafka to this
 * server's own consumer group and on to the streams, while the customer, the rider and the store follow one order from
 * placing to delivery. MockMvc keeps everything written to a stream in its response, so a test waits until the text
 * it expects is there. Order and delivery events come from two topics, so their order between the two is not fixed,
 * nor are the stream positions in between. Streams are opened with a MockMvc of the test's own, without Spring Boot's
 * printing of every response, which reads a stream's headers while a sender thread may be writing them.
 */
class LiveUpdatesApiTest extends ServerTestBase {

    private static final RequestPostProcessor CATALOG_ADMIN = user("binay").roles("CATALOG_ADMIN");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private WebApplicationContext context;
    @Autowired
    private LiveStreams streams;
    private MockMvc streamMvc;

    @BeforeEach
    void setUp() {
        streamMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        eventually(() -> assertThat(streams.isReady()).isTrue());
    }

    @Test
    void streamsShouldFollowOrderFromPlacedToDelivered() throws Exception {
        UUID customerId = staffAccount("CUSTOMER");
        RequestPostProcessor binay = user(customerId.toString()).roles("CUSTOMER");
        Place place = addStore();
        RequestPostProcessor operator = operatorOf(place.store);
        String milk = addProduct("Toned Milk", "28");
        receive(place.store, milk, 5);
        UUID riderId = staffAccount("RIDER");
        RequestPostProcessor rider = user(riderId.toString()).roles("RIDER");
        mockMvc.perform(put("/api/v1/admin/stores/{id}/riders/{accountId}", place.store, riderId)
                        .with(PLATFORM_ADMIN))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/riders/me/shift/start").with(rider)).andExpect(status().isOk());
        setQuantity(binay, place.store, milk, 2);
        String order = placeOrder(binay, place);

        MvcResult customerStream = open(get("/api/v1/orders/{orderId}/updates", order).with(binay));
        MvcResult riderStream = open(get("/api/v1/riders/me/updates").with(rider));
        MvcResult storeStream = open(get("/api/v1/admin/orders/updates").param("storeId", place.store)
                .with(operator));
        eventually(() -> {
            assertThat(received(customerStream)).contains("event:order\nid:1.0\ndata:{\"orderId\":\"" + order
                    + "\",\"status\":\"CONFIRMED\"");
            assertThat(received(riderStream)).contains("event:current-delivery\ndata:{\"delivery\":null}");
        });

        changeStatus(order, "PICKING").andExpect(status().isOk());
        changeStatus(order, "PACKED").andExpect(status().isOk());
        eventually(() -> {
            assertThat(received(customerStream))
                    .contains("data:{\"orderId\":\"" + order + "\",\"status\":\"PACKED\"")
                    .contains("\"status\":\"ASSIGNED\"")
                    .doesNotContain(riderId.toString());
            assertThat(received(riderStream)).contains("event:current-delivery\ndata:{\"delivery\":{\"orderId\":\""
                    + order + "\",\"storeId\":\"" + place.store + "\",\"status\":\"ASSIGNED\"");
            assertThat(received(storeStream))
                    .contains("event:order\ndata:{\"orderId\":\"" + order + "\",\"status\":\"PICKING\"")
                    .contains("event:order\ndata:{\"orderId\":\"" + order + "\",\"status\":\"PACKED\"")
                    .contains("\"status\":\"ASSIGNED\",\"riderId\":\"" + riderId + "\"");
        });

        mockMvc.perform(post("/api/v1/riders/me/deliveries/{orderId}/pickup", order).with(rider))
                .andExpect(status().isOk());
        eventually(() -> assertThat(received(customerStream))
                .contains("\"status\":\"OUT_FOR_DELIVERY\"")
                .contains("data:{\"orderId\":\"" + order + "\",\"status\":\"PICKED_UP\""));
        mockMvc.perform(post("/api/v1/riders/me/location").with(rider)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"latitude": %s, "longitude": %s}""".formatted(place.latitude, place.longitude)))
                .andExpect(status().isNoContent());
        eventually(() -> assertThat(received(customerStream))
                .contains("event:rider-location\nid:4.3\ndata:{\"latitude\":" + place.latitude));

        mockMvc.perform(post("/api/v1/riders/me/deliveries/{orderId}/deliver", order).with(rider))
                .andExpect(status().isOk());
        eventually(() -> {
            assertThat(received(customerStream)).contains("event:end\nid:5.4\ndata:{\"status\":\"DELIVERED\"}");
            assertThat(received(riderStream)).endsWith("event:current-delivery\ndata:{\"delivery\":null}\n\n");
        });
        mockMvc.perform(get("/api/v1/orders/{orderId}/updates", order).with(binay).header("Last-Event-ID", "5.4"))
                .andExpect(status().isNoContent());
    }

    @Test
    void streamsWhenCallerMayNotFollowShouldBeRefused() throws Exception {
        UUID customerId = staffAccount("CUSTOMER");
        Place place = addStore();
        String milk = addProduct("Toned Milk", "28");
        receive(place.store, milk, 5);
        RequestPostProcessor binay = user(customerId.toString()).roles("CUSTOMER");
        setQuantity(binay, place.store, milk, 1);
        String order = placeOrder(binay, place);

        mockMvc.perform(get("/api/v1/orders/{orderId}/updates", order)
                        .with(user(UUID.randomUUID().toString()).roles("CUSTOMER"))
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Content-Type", "application/problem+json"))
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
        mockMvc.perform(get("/api/v1/orders/{orderId}/updates", order)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/orders/{orderId}/updates", order)
                        .with(user(UUID.randomUUID().toString()).roles("RIDER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/riders/me/updates").with(binay)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/orders/updates").param("storeId", place.store).with(binay))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/orders/updates").param("storeId", place.store)
                        .with(operatorOf(addStore().store)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORE_NOT_RUN_BY_CALLER"));
    }

    /**
     * Opens a stream. Spring MVC sends a stream's headers with its first write, which the sender threads may make
     * after the request returns, so the headers are checked once something has arrived.
     */
    private MvcResult open(RequestBuilder request) throws Exception {
        MvcResult result = streamMvc.perform(request).andExpect(request().asyncStarted()).andReturn();
        eventually(() -> {
            assertThat(received(result)).startsWith("retry:");
            assertThat(result.getResponse().getHeader("X-Accel-Buffering")).isEqualTo("no");
            assertThat(result.getResponse().getContentType()).startsWith(MediaType.TEXT_EVENT_STREAM_VALUE);
        });
        return result;
    }

    private static String received(MvcResult result) throws UnsupportedEncodingException {
        return result.getResponse().getContentAsString();
    }

    private record Place(String store, double latitude, double longitude) {
    }

    private Place addStore() throws Exception {
        double latitude = ThreadLocalRandom.current().nextDouble(-58.0, -52.0);
        double longitude = ThreadLocalRandom.current().nextDouble(-170.0, 170.0);
        StringBuilder hours = new StringBuilder();
        for (String day : new String[]{"MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"}) {
            hours.append(hours.isEmpty() ? "" : ", ")
                    .append("{\"day\": \"%s\", \"opensAt\": \"00:00\", \"closesAt\": \"00:00\"}".formatted(day));
        }
        MvcResult result = mockMvc.perform(post("/api/v1/admin/stores").with(PLATFORM_ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Live updates test store",
                                  "address": "Southern Ocean",
                                  "latitude": %s,
                                  "longitude": %s,
                                  "serviceRadiusMeters": 1000,
                                  "timeZone": "Asia/Kolkata",
                                  "openingHours": [%s]
                                }""".formatted(latitude, longitude, hours)))
                .andExpect(status().isCreated())
                .andReturn();
        return new Place(JsonPath.read(result.getResponse().getContentAsString(), "$.id"), latitude, longitude);
    }

    private String addProduct(String name, String price) throws Exception {
        MvcResult category = mockMvc.perform(post("/api/v1/admin/categories").with(CATALOG_ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Live updates %s\"}".formatted(UUID.randomUUID())))
                .andExpect(status().isCreated())
                .andReturn();
        MvcResult product = mockMvc.perform(post("/api/v1/admin/products").with(CATALOG_ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "%s",
                                  "packSize": "500 ml",
                                  "categoryId": "%s",
                                  "mrp": %s,
                                  "price": %s,
                                  "maxPerOrder": 5
                                }""".formatted(name, JsonPath.read(category.getResponse().getContentAsString(),
                                "$.id"), price, price)))
                .andExpect(status().isCreated())
                .andReturn();
        return JsonPath.read(product.getResponse().getContentAsString(), "$.id");
    }

    private void receive(String store, String product, int quantity) throws Exception {
        mockMvc.perform(post("/api/v1/admin/inventory/receipts").with(PLATFORM_ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"storeId": "%s", "productId": "%s", "quantity": %d}"""
                                .formatted(store, product, quantity)))
                .andExpect(status().isOk());
    }

    private void setQuantity(RequestPostProcessor customer, String store, String product, int quantity)
            throws Exception {
        mockMvc.perform(put("/api/v1/cart/items/{productId}", product).with(customer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"storeId": "%s", "quantity": %d}""".formatted(store, quantity)))
                .andExpect(status().isOk());
    }

    /** Checks out the customer's cart and places a cash on delivery order; returns the order id. */
    private String placeOrder(RequestPostProcessor customer, Place place) throws Exception {
        String checkout = id(mockMvc.perform(post("/api/v1/checkouts").with(customer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"address": "Flat 4B, 12th Main, Indiranagar", "latitude": %s, "longitude": %s}"""
                                .formatted(place.latitude, place.longitude)))
                .andExpect(status().isCreated()));
        return id(mockMvc.perform(post("/api/v1/orders").with(customer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"checkoutId": "%s", "paymentMethod": "CASH_ON_DELIVERY"}""".formatted(checkout)))
                .andExpect(status().isCreated()));
    }

    private ResultActions changeStatus(String order, String status) throws Exception {
        return mockMvc.perform(post("/api/v1/admin/orders/{orderId}/status", order).with(PLATFORM_ADMIN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"status": "%s"}""".formatted(status)));
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
