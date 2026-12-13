package com.binaydungdung.quickcommerce.ordering.controllers;

import com.binaydungdung.quickcommerce.catalog.dtos.PageQuery;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.ordering.api.OrderPaymentFailure;
import com.binaydungdung.quickcommerce.ordering.api.OrderService;
import com.binaydungdung.quickcommerce.ordering.api.PlaceOrderFailure;
import com.binaydungdung.quickcommerce.ordering.api.PlacedOrder;
import com.binaydungdung.quickcommerce.ordering.dtos.OrderPageResponse;
import com.binaydungdung.quickcommerce.ordering.dtos.OrderResponse;
import com.binaydungdung.quickcommerce.ordering.dtos.PlaceOrderRequest;
import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
import com.binaydungdung.quickcommerce.shared.web.Problems;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.security.Principal;
import java.util.Map;
import java.util.UUID;

/**
 * For customers; the server's security rules check the role. Every endpoint works on the caller's own orders, named by
 * the subject of their access token; another customer's order answers 404, as if it did not exist. Answers are never
 * cached, since an order's status keeps changing.
 */
@RestController
@Tag(name = "Orders")
public class OrderController {

    public static final String ORDERS_PATH = "/api/v1/orders";
    public static final String ORDER_PATH = "/api/v1/orders/{orderId}";
    public static final String CANCEL_PATH = "/api/v1/orders/{orderId}/cancel";
    public static final String PAYMENT_PATH = "/api/v1/orders/{orderId}/payment";

    /** Every path of this controller, for the server's security rules. */
    public static final String[] ALL_PATHS = {ORDERS_PATH, ORDERS_PATH + "/**"};

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping(ORDERS_PATH)
    @Operation(summary = "Place an order from my checkout",
        description = """
            The order keeps the checkout's prices, and my cart is emptied. Cash on delivery is CONFIRMED at once. An \
            ONLINE order is PAYMENT_PENDING and comes with its payment: the app opens the gateway's checkout screen \
            with payment.gateway and payment.gatewayOrderId. Once the gateway captures the money the order is \
            CONFIRMED; when nobody pays by payment.payBy it is CANCELLED and its items go back to the store. If no \
            gateway could be reached, payment.checkout is null and POST /api/v1/orders/{orderId}/payment tries \
            again. A checkout becomes at most one order: sending the same checkoutId again answers 200 with that \
            order, so a request whose answer was lost can be sent again safely.""")
    @ApiResponse(responseCode = "201", description = "The new order")
    @ApiResponse(responseCode = "200", description = "The checkout had already become this order")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED or MALFORMED_REQUEST",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "The caller is not a customer", content = @Content)
    @ApiResponse(responseCode = "404", description = "CHECKOUT_NOT_FOUND",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "409", description = """
        CHECKOUT_EXPIRED: the hold ran out and the items went back to the store; CHECKOUT_REPLACED: I checked out \
        again after this checkout. Check out again either way.""",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> placeOrder(Principal principal, @Valid @RequestBody PlaceOrderRequest request) {
        return orderService.placeOrder(request.toCommand(accountId(principal))).fold(
                OrderController::placed,
                OrderController::problem);
    }

    @GetMapping(ORDERS_PATH)
    @Operation(summary = "List my orders", description = "Newest first.")
    @ApiResponse(responseCode = "200", description = "One page of my orders")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED: page or size out of range",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "The caller is not a customer", content = @Content)
    public ResponseEntity<OrderPageResponse> listOrders(Principal principal, @Valid PageQuery page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(OrderPageResponse.forCustomer(orderService.listOrders(accountId(principal), page.toPaging())));
    }

    @GetMapping(ORDER_PATH)
    @Operation(summary = "Get one of my orders")
    @ApiResponse(responseCode = "200", description = "The order")
    @ApiResponse(responseCode = "403", description = "The caller is not a customer", content = @Content)
    @ApiResponse(responseCode = "404", description = "ORDER_NOT_FOUND",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> getOrder(Principal principal, @PathVariable UUID orderId) {
        return orderService.findOrder(accountId(principal), new OrderId(orderId))
                .<ResponseEntity<?>>map(order -> ok(OrderResponse.forCustomer(order)))
                .orElseGet(OrderProblems::notFound);
    }

    @PostMapping(CANCEL_PATH)
    @Operation(summary = "Cancel one of my orders",
        description = """
            Possible until the store starts picking it; its items go back to the store. An ONLINE order that is not \
            paid yet has its payment cancelled too; a paid one gets its money back, shown under payment.refund. \
            Cancelling a cancelled order answers 200 with it.""")
    @ApiResponse(responseCode = "200", description = "The cancelled order")
    @ApiResponse(responseCode = "403", description = "The caller is not a customer", content = @Content)
    @ApiResponse(responseCode = "404", description = "ORDER_NOT_FOUND",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "409", description = "STATUS_CHANGE_NOT_ALLOWED: the store is already picking it, "
        + "with the order's status",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> cancelOrder(Principal principal, @PathVariable UUID orderId) {
        return orderService.cancelOrder(accountId(principal), new OrderId(orderId)).fold(
                order -> ok(OrderResponse.forCustomer(order)),
                OrderProblems::of);
    }

    @PostMapping(PAYMENT_PATH)
    @Operation(summary = "Open the payment of one of my orders at the gateway",
        description = """
            For a PAYMENT_PENDING order whose payment.checkout is null because no gateway could be reached. An \
            order that already has its gateway order answers 200 with it, so this is safe to send again.""")
    @ApiResponse(responseCode = "200", description = "The order, with payment.checkout")
    @ApiResponse(responseCode = "403", description = "The caller is not a customer", content = @Content)
    @ApiResponse(responseCode = "404", description = "ORDER_NOT_FOUND",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "409", description = """
        ORDER_NOT_AWAITING_PAYMENT, with the order's status: it is paid on delivery, already paid or cancelled; \
        PAYMENT_TIME_RAN_OUT: the order is confirmed if the gateway did take the money, and cancelled otherwise.""",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "503", description = "PAYMENT_GATEWAY_UNAVAILABLE: try again shortly",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> startPayment(Principal principal, @PathVariable UUID orderId) {
        return orderService.startPayment(accountId(principal), new OrderId(orderId)).fold(
                order -> ok(OrderResponse.forCustomer(order)),
                OrderController::problem);
    }

    private static ResponseEntity<OrderResponse> ok(OrderResponse order) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(order);
    }

    private static ResponseEntity<OrderResponse> placed(PlacedOrder placed) {
        OrderResponse order = OrderResponse.forCustomer(placed.order());
        if (!placed.newlyPlaced()) {
            return ok(order);
        }
        return ResponseEntity.created(URI.create(ORDERS_PATH + "/" + order.id()))
                .cacheControl(CacheControl.noStore())
                .body(order);
    }

    /** The access token's subject is the account id. */
    private static AccountId accountId(Principal principal) {
        return new AccountId(UUID.fromString(principal.getName()));
    }

    private static ResponseEntity<?> problem(PlaceOrderFailure failure) {
        if (failure instanceof PlaceOrderFailure.CheckoutNotFound) {
            return Problems.of(HttpStatus.NOT_FOUND, "CHECKOUT_NOT_FOUND", "There is no checkout with this id");
        }
        if (failure instanceof PlaceOrderFailure.CheckoutExpired) {
            return Problems.of(HttpStatus.CONFLICT, "CHECKOUT_EXPIRED",
                    "The checkout's hold ran out; check out again");
        }
        if (failure instanceof PlaceOrderFailure.CheckoutReplaced) {
            return Problems.of(HttpStatus.CONFLICT, "CHECKOUT_REPLACED",
                    "A newer checkout replaced this one; place the order from that one");
        }
        throw new IllegalStateException("No response defined for " + failure.getClass().getName());
    }

    private static ResponseEntity<?> problem(OrderPaymentFailure failure) {
        if (failure instanceof OrderPaymentFailure.OrderNotFound) {
            return OrderProblems.notFound();
        }
        if (failure instanceof OrderPaymentFailure.NotAwaitingPayment notAwaiting) {
            return Problems.of(HttpStatus.CONFLICT, "ORDER_NOT_AWAITING_PAYMENT",
                    "The order is " + notAwaiting.status() + " and does not wait for a payment",
                    Map.of("status", notAwaiting.status()));
        }
        if (failure instanceof OrderPaymentFailure.PaymentTimeRanOut) {
            return Problems.of(HttpStatus.CONFLICT, "PAYMENT_TIME_RAN_OUT",
                    "The time to pay for the order ran out");
        }
        if (failure instanceof OrderPaymentFailure.GatewayUnavailable) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header("Retry-After", "5")
                    .body(Problems.of(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENT_GATEWAY_UNAVAILABLE",
                            "No payment gateway can be reached now; try again shortly").getBody());
        }
        throw new IllegalStateException("No response defined for " + failure.getClass().getName());
    }
}