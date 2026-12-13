package com.binaydungdung.quickcommerce.ordering;

import com.binaydungdung.quickcommerce.notification.api.EmailMessage;
import com.binaydungdung.quickcommerce.payment.gateways.CapturedPayment;
import com.binaydungdung.quickcommerce.payment.gateways.SimulatedPaymentGateway;
import com.binaydungdung.quickcommerce.payment.security.SimulatedWebhookSignature;
import com.binaydungdung.quickcommerce.payment.services.GatewayOrderCloser;
import com.binaydungdung.quickcommerce.payment.services.PaymentExpiry;
import com.binaydungdung.quickcommerce.payment.services.RefundSender;
import com.binaydungdung.quickcommerce.support.ServerTestBase;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static com.binaydungdung.quickcommerce.messaging.testing.Eventually.eventually;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Checkout and order endpoints through the whole app: security rules, error bodies, the real database and the real
 * store, catalog, inventory and cart modules. A customer is a user whose name is a new account id, as the access
 * token's subject would be. Every test adds its own store at a random point in the Southern Ocean, far from the stores
 * other tests look for, and checks out to that same point, so the store it adds is the one that serves it. Online
 * orders are paid at the simulated gateway, whose signed webhooks confirm them and their refunds.
 */
public class OrderingApiTest extends ServerTestBase {

    private static final RequestPostProcessor CATALOG_ADMIN = user("binay").roles("CATALOG_ADMIN");
    private static final RequestPostProcessor STORE_OPERATOR = user("binay").roles("STORE_OPERATOR");
    private static final String ADMIN_ID = "4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private SimulatedPaymentGateway gateway;
    @Autowired
    private SimulatedWebhookSignature signature;
    @Autowired
    private PaymentExpiry paymentExpiry;
    @Autowired
    private RefundSender refundSender;
    @Autowired
    private GatewayOrderCloser gatewayOrderCloser;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void placeOrderShouldLetStorePackIt() throws Exception {
        RequestPostProcessor binay = newCustomer();
        Place place = addStore();
        String milk = addProduct("Toned Milk", "28", 5);
        String bread = addProduct("Brown Bread", "45", 3);
        receive(place.store, milk, 5);
        receive(place.store, bread, 3);
        setQuantity(binay, place.store, milk, 2);
        setQuantity(binay, place.store, bread, 1);

        String checkout = id(mockMvc.perform(checkout(place).with(binay))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.storeId").value(place.store))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].productId").value(milk))
                .andExpect(jsonPath("$.items[0].lineTotal.amount").value(56.00))
                .andExpect(jsonPath("$.total.amount").value(101.00))
                .andExpect(jsonPath("$.pricesChanged").value(false))
                .andExpect(jsonPath("$.deliveryAddress.address").value("Flat 4B, 12th Main, Indiranagar"))
                .andExpect(jsonPath("$.expiresAt").isNotEmpty()));
        assertStock(place.store, milk, 5, 2);

        String order = id(mockMvc.perform(placeOrder(checkout).with(binay))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.total.amount").value(101.00))
                .andExpect(jsonPath("$.paymentMethod").value("CASH_ON_DELIVERY")));
        mockMvc.perform(placeOrder(checkout).with(binay))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(order));
        mockMvc.perform(get("/api/v1/cart").with(binay)).andExpect(jsonPath("$.items").isEmpty());
        RequestPostProcessor operator = operatorOf(place.store);
        mockMvc.perform(get("/api/v1/admin/orders").with(operator)
                        .param("storeId", place.store).param("status", "CONFIRMED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orders[0].id").value(order))
                .andExpect(jsonPath("$.hasMore").value(false));
        mockMvc.perform(post("/api/v1/admin/orders/{orderId}/status", order).with(operator)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "CONFIRMED"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        changeStatus(order, "PICKING").andExpect(status().isOk());
        assertStock(place.store, milk, 5, 2);
        changeStatus(order, "PACKED").andExpect(status().isOk())
                .andExpect(jsonPath("$.history.length()").value(3))
                .andExpect(jsonPath("$.history[0].source").value("CUSTOMER"))
                .andExpect(jsonPath("$.history[0].changedBy").isNotEmpty())
                .andExpect(jsonPath("$.history[2].source").value("STORE"))
                .andExpect(jsonPath("$.history[2].changedBy").value(ADMIN_ID));
        assertStock(place.store, milk, 3, 0);
        changeStatus(order, "DELIVERED").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATUS_CHANGE_NOT_ALLOWED"))
                .andExpect(jsonPath("$.status").value("PACKED"));
        changeStatus(order, "OUT_FOR_DELIVERY").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATUS_CHANGE_NOT_ALLOWED"));

        mockMvc.perform(get("/api/v1/orders").with(binay))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orders.length()").value(1))
                .andExpect(jsonPath("$.orders[0].id").value(order))
                .andExpect(jsonPath("$.orders[0].status").value("PACKED"))
                .andExpect(jsonPath("$.orders[0].items[1].name").value("Brown Bread"))
                .andExpect(jsonPath("$.orders[0].history[2].source").value("STORE"))
                .andExpect(jsonPath("$.orders[0].history[2].changedBy").doesNotExist());
    }

    @Test
    void changeStatusWhenPackedShouldGoToRiderWhileCustomerTracksIt() throws Exception {
        UUID customerId = staffAccount("CUSTOMER");
        RequestPostProcessor binay = user(customerId.toString()).roles("CUSTOMER");
        Place place = addStore();
        String milk = addProduct("Toned Milk", "28", 5);
        receive(place.store, milk, 5);
        setQuantity(binay, place.store, milk, 2);
        String order = placeOrder(binay, place);
        UUID riderId = staffAccount("RIDER");
        RequestPostProcessor rider = user(riderId.toString()).roles("RIDER");
        mockMvc.perform(put("/api/v1/admin/stores/{id}/riders/{accountId}", place.store, riderId)
                        .with(PLATFORM_ADMIN))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/riders/me/shift/start").with(rider))
                .andExpect(jsonPath("$.status").value("AVAILABLE"));

        changeStatus(order, "PICKING").andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/orders/{orderId}/delivery", order).with(binay))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DELIVERY_NOT_FOUND"));
        changeStatus(order, "PACKED").andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/riders/me/delivery").with(rider))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delivery.orderId").value(order))
                .andExpect(jsonPath("$.delivery.status").value("ASSIGNED"))
                .andExpect(jsonPath("$.deliveryAddress.address").value("Flat 4B, 12th Main, Indiranagar"))
                .andExpect(jsonPath("$.items[0].name").value("Toned Milk"))
                .andExpect(jsonPath("$.items[0].quantity").value(2))
                .andExpect(jsonPath("$.cashToCollect.amount").value(56.00));
        mockMvc.perform(get("/api/v1/riders/me").with(rider))
                .andExpect(jsonPath("$.status").value("ON_DELIVERY"));
        mockMvc.perform(post("/api/v1/riders/me/shift/end").with(rider))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RIDER_ON_DELIVERY"));
        mockMvc.perform(get("/api/v1/orders/{orderId}/delivery", order).with(binay))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ASSIGNED"))
                .andExpect(jsonPath("$.riderLocation").doesNotExist());

        mockMvc.perform(post("/api/v1/riders/me/deliveries/{orderId}/pickup", order).with(rider))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PICKED_UP"));
        mockMvc.perform(post("/api/v1/riders/me/location").with(rider)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"latitude": %s, "longitude": %s}""".formatted(place.latitude, place.longitude)))
                .andExpect(status().isNoContent());
        eventually(() -> mockMvc.perform(get("/api/v1/orders/{orderId}/delivery", order).with(binay))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PICKED_UP"))
                .andExpect(jsonPath("$.riderLocation.latitude").value(place.latitude))
                .andExpect(jsonPath("$.riderId").doesNotExist()));
        mockMvc.perform(get("/api/v1/orders/{orderId}", order).with(binay))
                .andExpect(jsonPath("$.status").value("OUT_FOR_DELIVERY"));

        mockMvc.perform(post("/api/v1/riders/me/deliveries/{orderId}/deliver", order).with(rider))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DELIVERED"));
        mockMvc.perform(get("/api/v1/admin/orders").with(PLATFORM_ADMIN)
                        .param("storeId", place.store).param("status", "DELIVERED"))
                .andExpect(jsonPath("$.orders[0].id").value(order))
                .andExpect(jsonPath("$.orders[0].history.length()").value(5))
                .andExpect(jsonPath("$.orders[0].history[3].source").value("RIDER"))
                .andExpect(jsonPath("$.orders[0].history[3].changedBy").value(riderId.toString()))
                .andExpect(jsonPath("$.orders[0].history[4].status").value("DELIVERED"))
                .andExpect(jsonPath("$.orders[0].history[4].source").value("RIDER"));
        mockMvc.perform(get("/api/v1/riders/me").with(rider))
                .andExpect(jsonPath("$.status").value("AVAILABLE"));
        mockMvc.perform(get("/api/v1/riders/me/delivery").with(rider))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NO_CURRENT_DELIVERY"));

        String number = order.substring(0, 8).toUpperCase(Locale.ROOT);
        List<EmailMessage> emails = emailsSentTo(emailOf(customerId), 3);
        assertThat(emails).extracting(EmailMessage::subject).containsExactly(
                "Your order " + number + " is confirmed",
                "Your order " + number + " is on its way",
                "Your order " + number + " was delivered");
        assertThat(emails.get(0).body()).startsWith("Hi Binay,\n\nOrdering test store has your order")
                .contains("- 2 x Toned Milk (500 g): ₹56.00", "You pay ₹56.00 in cash when it arrives.");
    }

    @Test
    void listDeliveriesWhenNoRiderShouldShowOrderWaiting() throws Exception {
        RequestPostProcessor binay = newCustomer();
        Place place = addStore();
        String milk = addProduct("Toned Milk", "28", 5);
        receive(place.store, milk, 5);
        setQuantity(binay, place.store, milk, 1);
        String order = placeOrder(binay, place);
        RequestPostProcessor operator = operatorOf(place.store);
        changeStatus(order, "PICKING").andExpect(status().isOk());
        changeStatus(order, "PACKED").andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/admin/deliveries").with(operator).param("storeId", place.store))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].orderId").value(order))
                .andExpect(jsonPath("$[0].status").value("WAITING_FOR_RIDER"));
        mockMvc.perform(get("/api/v1/admin/deliveries").with(operator).param("storeId", addStore().store))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORE_NOT_RUN_BY_CALLER"));

        UUID riderId = staffAccount("RIDER");
        mockMvc.perform(put("/api/v1/admin/stores/{id}/riders/{accountId}", place.store, riderId).with(operator))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/riders/me/shift/start").with(user(riderId.toString()).roles("RIDER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ON_DELIVERY"));
        mockMvc.perform(get("/api/v1/admin/deliveries").with(operator).param("storeId", place.store))
                .andExpect(jsonPath("$[0].status").value("ASSIGNED"))
                .andExpect(jsonPath("$[0].riderId").value(riderId.toString()));
    }

    @Test
    void startCheckoutWhenStoreBusyShouldRefuseUntilRiderStarts() throws Exception {
        Place place = addStore();
        String milk = addProduct("Toned Milk", "28", 5);
        receive(place.store, milk, 20);
        mockMvc.perform(estimate(place))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serviceable").value(true))
                .andExpect(jsonPath("$.storeId").value(place.store))
                .andExpect(jsonPath("$.estimatedDeliveryMinutes").value(5))
                .andExpect(jsonPath("$.storeBusy").value(false));

        RequestPostProcessor first = newCustomer();
        setQuantity(first, place.store, milk, 1);
        String checkout = id(mockMvc.perform(checkout(place).with(first))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.estimatedDeliveryMinutes").value(5)));
        mockMvc.perform(placeOrder(checkout).with(first))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.promisedBy").isNotEmpty());
        for (int i = 1; i < 10; i++) {
            RequestPostProcessor customer = newCustomer();
            setQuantity(customer, place.store, milk, 1);
            placeOrder(customer, place);
        }

        mockMvc.perform(estimate(place))
                .andExpect(jsonPath("$.estimatedDeliveryMinutes").value(5 + 10 * 20))
                .andExpect(jsonPath("$.storeBusy").value(true));
        RequestPostProcessor eleventh = newCustomer();
        setQuantity(eleventh, place.store, milk, 1);
        mockMvc.perform(checkout(place).with(eleventh))
                .andExpect(status().isConflict())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "60"))
                .andExpect(jsonPath("$.code").value("STORE_BUSY"));

        UUID riderId = staffAccount("RIDER");
        mockMvc.perform(put("/api/v1/admin/stores/{id}/riders/{accountId}", place.store, riderId)
                        .with(PLATFORM_ADMIN))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/riders/me/shift/start").with(user(riderId.toString()).roles("RIDER")))
                .andExpect(status().isOk());
        mockMvc.perform(estimate(place))
                .andExpect(jsonPath("$.storeBusy").value(false));
        mockMvc.perform(checkout(place).with(eleventh))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.estimatedDeliveryMinutes").value(5 + 10 * 20));
    }

    @Test
    void estimateWhenNoStoreServesShouldHaveNoEstimate() throws Exception {
        mockMvc.perform(get("/api/v1/deliveries/estimate").param("latitude", "-80.0").param("longitude", "0.0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serviceable").value(false))
                .andExpect(jsonPath("$.reason").value("NOT_SERVICEABLE"));
        mockMvc.perform(get("/api/v1/deliveries/estimate").param("latitude", "91"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void placeOrderWhenOnlineShouldWaitUntilSignedWebhookConfirms() throws Exception {
        RequestPostProcessor binay = newCustomer();
        Place place = addStore();
        String lassi = addProduct("Sweet Lassi", "40", 5);
        receive(place.store, lassi, 5);
        setQuantity(binay, place.store, lassi, 2);
        String checkout = id(mockMvc.perform(checkout(place).with(binay)).andExpect(status().isCreated()));

        MvcResult placed = mockMvc.perform(placeOrder(checkout, "ONLINE").with(binay))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PAYMENT_PENDING"))
                .andExpect(jsonPath("$.paymentMethod").value("ONLINE"))
                .andExpect(jsonPath("$.payment.status").value("PENDING"))
                .andExpect(jsonPath("$.payment.amount.amount").value(80.00))
                .andExpect(jsonPath("$.payment.gateway").value("SIMULATED"))
                .andExpect(jsonPath("$.payment.payBy").isNotEmpty())
                .andExpect(jsonPath("$.payment.checkout.gateway").value("SIMULATED"))
                .andExpect(jsonPath("$.payment.checkout.key").doesNotExist())
                .andExpect(jsonPath("$.payment.checkout.clientSecret").doesNotExist())
                .andReturn();
        String order = JsonPath.read(placed.getResponse().getContentAsString(), "$.id");
        String gatewayOrderId = JsonPath.read(placed.getResponse().getContentAsString(), "$.payment.gatewayOrderId");
        assertThat((String) JsonPath.read(placed.getResponse().getContentAsString(), "$.payment.checkout.orderId"))
                .isEqualTo(gatewayOrderId);
        assertStock(place.store, lassi, 5, 2);
        mockMvc.perform(get("/api/v1/cart").with(binay)).andExpect(jsonPath("$.items").isEmpty());
        changeStatus(order, "PICKING").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATUS_CHANGE_NOT_ALLOWED"))
                .andExpect(jsonPath("$.status").value("PAYMENT_PENDING"));
        mockMvc.perform(post("/api/v1/orders/{orderId}/payment", order).with(binay))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payment.gatewayOrderId").value(gatewayOrderId));

        CapturedPayment captured = gateway.pay(gatewayOrderId);
        mockMvc.perform(capturedWebhook(gatewayOrderId, captured.gatewayPaymentId(), "80.00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("APPLIED"));

        mockMvc.perform(get("/api/v1/orders/{orderId}", order).with(binay))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.history[0].status").value("PAYMENT_PENDING"))
                .andExpect(jsonPath("$.history[1].status").value("CONFIRMED"))
                .andExpect(jsonPath("$.payment.status").value("PAID"))
                .andExpect(jsonPath("$.payment.paidAt").isNotEmpty())
                .andExpect(jsonPath("$.payment.checkout").doesNotExist());
        mockMvc.perform(post("/api/v1/orders/{orderId}/payment", order).with(binay))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_AWAITING_PAYMENT"))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
        changeStatus(order, "PICKING").andExpect(status().isOk());
        changeStatus(order, "PACKED").andExpect(status().isOk());
        assertStock(place.store, lassi, 3, 0);
    }

    @Test
    void cancelOrderWhenPaidOnlineShouldRefundAndWebhookShouldMarkRefunded() throws Exception {
        UUID customerId = staffAccount("CUSTOMER");
        RequestPostProcessor binay = user(customerId.toString()).roles("CUSTOMER");
        Place place = addStore();
        String curd = addProduct("Fresh Curd", "35", 5);
        receive(place.store, curd, 5);
        setQuantity(binay, place.store, curd, 2);
        String order = placeOnlineOrder(binay, place);
        String gatewayOrderId = JsonPath.read(mockMvc.perform(get("/api/v1/orders/{orderId}", order).with(binay))
                .andReturn().getResponse().getContentAsString(), "$.payment.gatewayOrderId");
        CapturedPayment captured = gateway.pay(gatewayOrderId);
        mockMvc.perform(capturedWebhook(gatewayOrderId, captured.gatewayPaymentId(), "70.00"))
                .andExpect(jsonPath("$.outcome").value("APPLIED"));

        mockMvc.perform(post("/api/v1/orders/{orderId}/cancel", order).with(binay))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.payment.status").value("PAID"))
                .andExpect(jsonPath("$.payment.refund.status").value("PENDING"))
                .andExpect(jsonPath("$.payment.refund.amount.amount").value(70.00))
                .andExpect(jsonPath("$.payment.refund.refundedAt").doesNotExist());
        assertStock(place.store, curd, 5, 0);

        refundSender.sendDue();
        MvcResult payment = mockMvc.perform(get("/api/v1/admin/payments").with(PLATFORM_ADMIN).param("orderId", order))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refund.status").value("PROCESSING"))
                .andExpect(jsonPath("$.refund.reason").value("ORDER_CANCELLED"))
                .andExpect(jsonPath("$.refund.round").value(1))
                .andReturn();
        String refundId = JsonPath.read(payment.getResponse().getContentAsString(), "$.refund.id");
        String gatewayRefundId = JsonPath.read(payment.getResponse().getContentAsString(), "$.refund.gatewayRefundId");

        mockMvc.perform(refundProcessedWebhook(refundId, gatewayRefundId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("APPLIED"));
        mockMvc.perform(get("/api/v1/orders/{orderId}", order).with(binay))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payment.refund.status").value("REFUNDED"))
                .andExpect(jsonPath("$.payment.refund.refundedAt").isNotEmpty());
        mockMvc.perform(get("/api/v1/admin/refunds/{refundId}", refundId).with(PLATFORM_ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"));
        mockMvc.perform(get("/api/v1/admin/refunds/{refundId}", refundId).with(STORE_OPERATOR))
                .andExpect(status().isForbidden());

        String number = order.substring(0, 8).toUpperCase(Locale.ROOT);
        List<EmailMessage> emails = emailsSentTo(emailOf(customerId), 3);
        assertThat(emails).extracting(EmailMessage::subject).containsExactlyInAnyOrder(
                "Your order " + number + " is confirmed",
                "Your order " + number + " was cancelled",
                "Your refund for order " + number + " is done");
        assertThat(bodyOf(emails, "Your order " + number + " is confirmed")).contains("You paid ₹70.00 online.");
        assertThat(bodyOf(emails, "Your order " + number + " was cancelled"))
                .contains("You cancelled your order", "The ₹70.00 you paid is on its way");
    }

    @Test
    void cancelOrderWhenUnpaidOnlineOrTimeRanOutShouldReturnItems() throws Exception {
        RequestPostProcessor binay = newCustomer();
        Place place = addStore();
        String buttermilk = addProduct("Buttermilk", "15", 5);
        receive(place.store, buttermilk, 6);

        setQuantity(binay, place.store, buttermilk, 2);
        String cancelled = placeOnlineOrder(binay, place);
        assertStock(place.store, buttermilk, 6, 2);
        MvcResult cancelledAnswer = mockMvc.perform(post("/api/v1/orders/{orderId}/cancel", cancelled).with(binay))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.payment.status").value("CANCELLED"))
                .andExpect(jsonPath("$.payment.checkout").doesNotExist())
                .andReturn();
        String cancelledGatewayOrder = JsonPath.read(cancelledAnswer.getResponse().getContentAsString(),
                "$.payment.gatewayOrderId");
        assertStock(place.store, buttermilk, 6, 0);

        setQuantity(binay, place.store, buttermilk, 3);
        String runOut = placeOnlineOrder(binay, place);
        assertStock(place.store, buttermilk, 6, 3);
        jdbc.update("""
                UPDATE payment.payments SET created_at = created_at - interval '1 hour',
                                            expires_at = now() - interval '1 second'
                WHERE order_id = ?""", UUID.fromString(runOut));
        paymentExpiry.expireRunOut();

        mockMvc.perform(get("/api/v1/orders/{orderId}", runOut).with(binay))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.payment.status").value("EXPIRED"));
        mockMvc.perform(post("/api/v1/orders/{orderId}/payment", runOut).with(binay))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_AWAITING_PAYMENT"));
        assertStock(place.store, buttermilk, 6, 0);

        String runOutGatewayOrder = JsonPath.read(mockMvc.perform(get("/api/v1/orders/{orderId}", runOut).with(binay))
                .andReturn().getResponse().getContentAsString(), "$.payment.gatewayOrderId");
        gatewayOrderCloser.closeEnded();
        assertThat(gateway.isClosed(cancelledGatewayOrder)).isTrue();
        assertThat(gateway.isClosed(runOutGatewayOrder)).isTrue();
        assertThatThrownBy(() -> gateway.pay(runOutGatewayOrder)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void startCheckoutWhenStockIsShortShouldListShortageAndHoldNothing() throws Exception {
        RequestPostProcessor binay = newCustomer();
        Place place = addStore();
        String milk = addProduct("Curd", "35", 5);
        String bread = addProduct("Paneer", "90", 5);
        receive(place.store, milk, 1);
        receive(place.store, bread, 4);
        setQuantity(binay, place.store, milk, 2);
        setQuantity(binay, place.store, bread, 2);

        mockMvc.perform(checkout(place).with(binay))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OUT_OF_STOCK"))
                .andExpect(jsonPath("$.shortages.length()").value(1))
                .andExpect(jsonPath("$.shortages[0].productId").value(milk))
                .andExpect(jsonPath("$.shortages[0].requested").value(2))
                .andExpect(jsonPath("$.shortages[0].available").value(1));

        assertStock(place.store, milk, 1, 0);
        assertStock(place.store, bread, 4, 0);
    }

    @Test
    void cancelOrderWhenBeforePickingShouldReturnItemsToStore() throws Exception {
        RequestPostProcessor binay = newCustomer();
        Place place = addStore();
        String milk = addProduct("Butter", "56", 5);
        receive(place.store, milk, 4);

        setQuantity(binay, place.store, milk, 3);
        String cancelled = placeOrder(binay, place);
        assertStock(place.store, milk, 4, 3);
        mockMvc.perform(post("/api/v1/orders/{orderId}/cancel", cancelled).with(binay))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        assertStock(place.store, milk, 4, 0);

        setQuantity(binay, place.store, milk, 1);
        String picking = placeOrder(binay, place);
        changeStatus(picking, "PICKING").andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/orders/{orderId}/cancel", picking).with(binay))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATUS_CHANGE_NOT_ALLOWED"))
                .andExpect(jsonPath("$.status").value("PICKING"));
        assertStock(place.store, milk, 4, 1);
    }

    @Test
    void startCheckoutWhenNoStoreServesOrCartEmptyShouldRefuse() throws Exception {
        RequestPostProcessor binay = newCustomer();
        Place place = addStore();

        mockMvc.perform(post("/api/v1/checkouts").with(binay)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"address": "Somewhere", "latitude": 85.0, "longitude": 0.0}"""))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("NOT_SERVICEABLE"));
        mockMvc.perform(checkout(place).with(binay))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CART_EMPTY"));
        mockMvc.perform(post("/api/v1/checkouts").with(binay)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"address": " ", "latitude": 91.0}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.length()").value(3));
    }

    @Test
    void ordersWhenNotOwnOrderShouldReturn404() throws Exception {
        RequestPostProcessor binay = newCustomer();
        RequestPostProcessor someoneElse = newCustomer();
        Place place = addStore();
        String milk = addProduct("Ghee", "120", 5);
        receive(place.store, milk, 4);
        setQuantity(binay, place.store, milk, 1);
        String checkout = id(mockMvc.perform(checkout(place).with(binay)).andExpect(status().isCreated()));

        mockMvc.perform(placeOrder(checkout).with(someoneElse))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CHECKOUT_NOT_FOUND"));
        String order = id(mockMvc.perform(placeOrder(checkout).with(binay)).andExpect(status().isCreated()));

        mockMvc.perform(get("/api/v1/orders/{orderId}", order).with(someoneElse))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
        mockMvc.perform(post("/api/v1/orders/{orderId}/cancel", order).with(someoneElse))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/orders").with(someoneElse)).andExpect(jsonPath("$.orders").isEmpty());
        mockMvc.perform(get("/api/v1/orders/{orderId}", order).with(binay))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
    }

    @Test
    void storeOrdersWhenOperatorDoesNotRunStoreShouldRefuse() throws Exception {
        RequestPostProcessor binay = newCustomer();
        Place place = addStore();
        Place otherPlace = addStore();
        String milk = addProduct("Buttermilk", "20", 5);
        receive(place.store, milk, 2);
        setQuantity(binay, place.store, milk, 1);
        String order = placeOrder(binay, place);
        RequestPostProcessor otherOperator = operatorOf(otherPlace.store);

        mockMvc.perform(get("/api/v1/admin/orders").with(otherOperator)
                        .param("storeId", place.store).param("status", "CONFIRMED"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORE_NOT_RUN_BY_CALLER"));
        mockMvc.perform(post("/api/v1/admin/orders/{orderId}/status", order).with(otherOperator)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "PICKING"}"""))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
        mockMvc.perform(get("/api/v1/orders/{orderId}", order).with(binay))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        mockMvc.perform(post("/api/v1/admin/orders/{orderId}/status", order).with(operatorOf(place.store))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "PICKING"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PICKING"));
    }

    @Test
    void orderEndpointsWhenRoleIsWrongShouldReturn403() throws Exception {
        String order = UUID.randomUUID().toString();

        mockMvc.perform(get("/api/v1/orders")).andExpect(status().isUnauthorized());
        for (String role : new String[]{"RIDER", "STORE_OPERATOR", "CATALOG_ADMIN", "CAMPAIGN_MANAGER",
                "PLATFORM_ADMIN"}) {
            RequestPostProcessor caller = user(UUID.randomUUID().toString()).roles(role);
            mockMvc.perform(post("/api/v1/checkouts").with(caller)).andExpect(status().isForbidden());
            mockMvc.perform(placeOrder(UUID.randomUUID().toString()).with(caller)).andExpect(status().isForbidden());
            mockMvc.perform(get("/api/v1/orders").with(caller)).andExpect(status().isForbidden());
            mockMvc.perform(post("/api/v1/orders/{orderId}/cancel", order).with(caller))
                    .andExpect(status().isForbidden());
        }
        for (String role : new String[]{"CUSTOMER", "RIDER", "CATALOG_ADMIN", "CAMPAIGN_MANAGER"}) {
            RequestPostProcessor caller = user(UUID.randomUUID().toString()).roles(role);
            mockMvc.perform(get("/api/v1/admin/orders").with(caller)).andExpect(status().isForbidden());
            mockMvc.perform(post("/api/v1/admin/orders/{orderId}/status", order).with(caller))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(post("/api/v1/admin/orders/{orderId}/status", order).with(PLATFORM_ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "PICKING"}"""))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
    }

    /** A store and the point it stands on. */
    private record Place(String store, double latitude, double longitude) {
    }

    /** The address staffAccount gives an account. */
    private static String emailOf(UUID accountId) {
        return "binay+" + accountId + "@example.com";
    }

    /** A customer as the access token would make one: the name is the account id. */
    private static RequestPostProcessor newCustomer() {
        return user(UUID.randomUUID().toString()).roles("CUSTOMER");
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
                                  "name": "Ordering test store",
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

    private String addProduct(String name, String price, int maxPerOrder) throws Exception {
        MvcResult category = mockMvc.perform(post("/api/v1/admin/categories").with(CATALOG_ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Ordering %s\"}".formatted(UUID.randomUUID())))
                .andExpect(status().isCreated())
                .andReturn();
        MvcResult product = mockMvc.perform(post("/api/v1/admin/products").with(CATALOG_ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "%s",
                                  "packSize": "500 g",
                                  "categoryId": "%s",
                                  "mrp": %s,
                                  "price": %s,
                                  "maxPerOrder": %d
                                }""".formatted(name, JsonPath.read(category.getResponse().getContentAsString(),
                                "$.id"), price, price, maxPerOrder)))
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

    private void assertStock(String store, String product, int onHand, int reserved) throws Exception {
        mockMvc.perform(get("/api/v1/admin/inventory/stock").with(PLATFORM_ADMIN)
                        .param("storeId", store).param("productId", product))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onHand").value(onHand))
                .andExpect(jsonPath("$.reserved").value(reserved));
    }

    /** Checks out the customer's cart and places the order; returns the order id. */
    private String placeOrder(RequestPostProcessor customer, Place place) throws Exception {
        String checkout = id(mockMvc.perform(checkout(place).with(customer)).andExpect(status().isCreated()));
        return id(mockMvc.perform(placeOrder(checkout).with(customer)).andExpect(status().isCreated()));
    }

    /** Checks out the customer's cart and places it as an online order; returns the order id. */
    private String placeOnlineOrder(RequestPostProcessor customer, Place place) throws Exception {
        String checkout = id(mockMvc.perform(checkout(place).with(customer)).andExpect(status().isCreated()));
        return id(mockMvc.perform(placeOrder(checkout, "ONLINE").with(customer)).andExpect(status().isCreated()));
    }

    /** The simulated gateway's signed webhook saying that it captured the amount for the gateway order. */
    private MockHttpServletRequestBuilder capturedWebhook(String gatewayOrderId, String gatewayPaymentId,
                                                          String amount) {
        String event = """
                {"id": "evt_%s", "type": "payment.captured", "gatewayOrderId": "%s", "gatewayPaymentId": "%s",
                 "amount": %s, "currency": "INR"}""".formatted(UUID.randomUUID(), gatewayOrderId, gatewayPaymentId,
                amount);
        Instant now = Instant.now();
        return post("/api/v1/payments/webhooks/simulated")
                .contentType(MediaType.APPLICATION_JSON)
                .content(event)
                .header("X-Webhook-Timestamp", String.valueOf(now.getEpochSecond()))
                .header("X-Webhook-Signature", signature.sign(now, event));
    }

    /** The simulated gateway's signed webhook saying that the first round of our refund reached the customer. */
    private MockHttpServletRequestBuilder refundProcessedWebhook(String refundId, String gatewayRefundId) {
        String event = """
                {"id": "evt_%s", "type": "refund.processed", "refundId": "%s", "refundRound": 1,
                 "gatewayRefundId": "%s"}""".formatted(UUID.randomUUID(), refundId, gatewayRefundId);
        Instant now = Instant.now();
        return post("/api/v1/payments/webhooks/simulated")
                .contentType(MediaType.APPLICATION_JSON)
                .content(event)
                .header("X-Webhook-Timestamp", String.valueOf(now.getEpochSecond()))
                .header("X-Webhook-Signature", signature.sign(now, event));
    }

    private ResultActions changeStatus(String order, String status) throws Exception {
        return mockMvc.perform(post("/api/v1/admin/orders/{orderId}/status", order).with(PLATFORM_ADMIN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"status": "%s"}""".formatted(status)));
    }

    private static MockHttpServletRequestBuilder checkout(Place place) {
        return post("/api/v1/checkouts")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"address": "Flat 4B, 12th Main, Indiranagar", "latitude": %s, "longitude": %s}"""
                        .formatted(place.latitude, place.longitude));
    }

    /** Asked without signing in, as the app does before the customer has an account. */
    private static MockHttpServletRequestBuilder estimate(Place place) {
        return get("/api/v1/deliveries/estimate")
                .param("latitude", String.valueOf(place.latitude))
                .param("longitude", String.valueOf(place.longitude));
    }

    private static MockHttpServletRequestBuilder placeOrder(String checkout) {
        return placeOrder(checkout, "CASH_ON_DELIVERY");
    }

    private static MockHttpServletRequestBuilder placeOrder(String checkout, String paymentMethod) {
        return post("/api/v1/orders")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"checkoutId": "%s", "paymentMethod": "%s"}""".formatted(checkout, paymentMethod));
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
    }

    /** Order and refund emails come from two topics, so the refund email can be queued before the order's last one. */
    private static String bodyOf(List<EmailMessage> emails, String subject) {
        return emails.stream().filter(email -> email.subject().equals(subject)).findFirst().orElseThrow().body();
    }
}
