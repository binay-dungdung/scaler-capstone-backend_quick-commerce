package com.binaydungdung.quickcommerce.ordering.web;

import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.ordering.api.OrderService;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** For the people who run a store; the server's security rules check the role. */
@RestController
@Tag(name = "Orders admin")
public class AdminOrderController {

    public static final String ORDERS_PATH = "/api/v1/admin/orders";
    public static final String STATUS_PATH = "/api/v1/admin/orders/{orderId}/status";

    /** Every path of this controller, for the server's security rules. */
    public static final String[] ALL_PATHS = {ORDERS_PATH, ORDERS_PATH + "/**"};

    private final OrderService orderService;

    public AdminOrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @GetMapping(ORDERS_PATH)
    @Operation(summary = "List a store's orders with one status",
        description = "Oldest first, the order in which the store works through them.")
    @ApiResponse(responseCode = "200", description = "One page of the store's orders")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED: storeId or status missing or invalid, "
        + "or page or size out of range",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "The caller is not a store operator or platform admin",
        content = @Content)
    public ResponseEntity<OrderPageResponse> listStoreOrders(@Valid StoreOrdersQuery query, @Valid PageQuery page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(OrderPageResponse.of(orderService.listStoreOrders(new StoreId(query.storeId()), query.status(),
                        page.toPaging())));
    }

    @PostMapping(STATUS_PATH)
    @Operation(summary = "Move an order to its next status",
        description = """
            CONFIRMED, PICKING, PACKED, OUT_FOR_DELIVERY and DELIVERED, one step at a time. PACKED takes the items out \
            of the store's stock. CANCELLED is possible while CONFIRMED or PICKING, gives the items back and refunds \
            an ONLINE order's payment. Moving an order to the status it has answers 200 and changes nothing. A \
            PAYMENT_PENDING order cannot be moved: only its payment confirms or cancels it.""")
    @ApiResponse(responseCode = "200", description = "The order after the change")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED or MALFORMED_REQUEST",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "The caller is not a store operator or platform admin",
        content = @Content)
    @ApiResponse(responseCode = "404", description = "ORDER_NOT_FOUND",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "409", description = "STATUS_CHANGE_NOT_ALLOWED, with the order's status",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> changeStatus(@PathVariable UUID orderId,
                                          @Valid @RequestBody ChangeOrderStatusRequest request) {
        return orderService.changeStatus(new OrderId(orderId), request.status()).fold(
                order -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(OrderResponse.of(order)),
                OrderProblems::of);
    }
}