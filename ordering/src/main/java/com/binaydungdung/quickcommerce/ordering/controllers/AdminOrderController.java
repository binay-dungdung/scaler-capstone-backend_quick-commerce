package com.binaydungdung.quickcommerce.ordering.controllers;

import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.ordering.api.OrderService;
import com.binaydungdung.quickcommerce.ordering.dtos.ChangeOrderStatusRequest;
import com.binaydungdung.quickcommerce.ordering.dtos.OrderPageResponse;
import com.binaydungdung.quickcommerce.ordering.dtos.OrderResponse;
import com.binaydungdung.quickcommerce.ordering.dtos.PageQuery;
import com.binaydungdung.quickcommerce.ordering.dtos.StoreOrdersQuery;
import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
import com.binaydungdung.quickcommerce.shared.web.Problems;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreOperatorService;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreStaff;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * For the people who run a store; the server's security rules check the role. A store operator sees and moves only the
 * orders of the stores they run: listing another store's orders is 403 STORE_NOT_RUN_BY_CALLER, and an order of
 * another store is 404 ORDER_NOT_FOUND, as if it did not exist. Platform admins reach every store. The answers show
 * the account behind every status change, which customers never see.
 */
@RestController
@Tag(name = "Orders admin")
public class AdminOrderController {

    public static final String ORDERS_PATH = "/api/v1/admin/orders";
    public static final String STATUS_PATH = "/api/v1/admin/orders/{orderId}/status";

    /** Every path of this controller, for the server's security rules. */
    public static final String[] ALL_PATHS = {ORDERS_PATH, ORDERS_PATH + "/**"};

    private final OrderService orderService;
    private final StoreOperatorService storeOperators;

    public AdminOrderController(OrderService orderService, StoreOperatorService storeOperators) {
        this.orderService = orderService;
        this.storeOperators = storeOperators;
    }

    @GetMapping(ORDERS_PATH)
    @Operation(summary = "List a store's orders with one status",
        description = "Oldest first, the order in which the store works through them.")
    @ApiResponse(responseCode = "200", description = "One page of the store's orders")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED: storeId or status missing or invalid, "
        + "or page or size out of range",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "The caller is not a store operator or platform admin, or "
        + "STORE_NOT_RUN_BY_CALLER: a store operator who does not run this store",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> listStoreOrders(@Valid StoreOrdersQuery query, @Valid PageQuery page,
                                             HttpServletRequest http) {
        if (!storeOperators.runsStore(StoreStaff.of(http), new StoreId(query.storeId()))) {
            return Problems.of(HttpStatus.FORBIDDEN, "STORE_NOT_RUN_BY_CALLER", "You do not run this store");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(OrderPageResponse.forStaff(orderService.listStoreOrders(new StoreId(query.storeId()),
                        query.status(), page.toPaging())));
    }

    @PostMapping(STATUS_PATH)
    @Operation(summary = "Move an order to its next status",
        description = """
            CONFIRMED, PICKING and PACKED, one step at a time. PACKED takes the items out of the store's stock; after \
            that only the rider moves the order, to OUT_FOR_DELIVERY and DELIVERED. CANCELLED is possible while \
            CONFIRMED or PICKING, gives the items back and refunds an ONLINE order's payment. Moving an order to the \
            status it has answers 200 and changes nothing. A PAYMENT_PENDING order cannot be moved: only its payment \
            confirms or cancels it.""")
    @ApiResponse(responseCode = "200", description = "The order after the change")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED or MALFORMED_REQUEST",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "The caller is not a store operator or platform admin",
        content = @Content)
    @ApiResponse(responseCode = "404", description = "ORDER_NOT_FOUND, also for an order of a store the caller "
        + "does not run",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "409", description = "STATUS_CHANGE_NOT_ALLOWED, with the order's status",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> changeStatus(@PathVariable UUID orderId,
                                          @Valid @RequestBody ChangeOrderStatusRequest request,
                                          HttpServletRequest http) {
        StoreStaff staff = StoreStaff.of(http);
        OrderId id = new OrderId(orderId);
        boolean runsOrderStore = orderService.findOrderStore(id)
                .map(store -> storeOperators.runsStore(staff, store))
                .orElse(false);
        if (!runsOrderStore) {
            return OrderProblems.notFound();
        }
        return orderService.changeStatus(id, request.status(), staff.accountId()).fold(
                order -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(OrderResponse.forStaff(order)),
                OrderProblems::of);
    }
}