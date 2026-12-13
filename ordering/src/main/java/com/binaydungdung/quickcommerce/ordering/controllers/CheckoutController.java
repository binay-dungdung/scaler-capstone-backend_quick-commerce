package com.binaydungdung.quickcommerce.ordering.controllers;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutFailure;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutService;
import com.binaydungdung.quickcommerce.ordering.dtos.CheckoutResponse;
import com.binaydungdung.quickcommerce.ordering.dtos.StartCheckoutRequest;
import com.binaydungdung.quickcommerce.shared.web.ApiDocs;
import com.binaydungdung.quickcommerce.shared.web.Problems;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.Map;
import java.util.UUID;

/** For customers; the server's security rules check the role. A checkout always takes the caller's own cart. */
@RestController
@Tag(name = "Orders")
public class CheckoutController {

    public static final String PATH = "/api/v1/checkouts";

    /** Every path of this controller, for the server's security rules. */
    public static final String[] ALL_PATHS = {PATH, PATH + "/**"};

    private static final String STORE_BUSY_RETRY_AFTER = "60";

    private final CheckoutService checkoutService;

    public CheckoutController(CheckoutService checkoutService) {
        this.checkoutService = checkoutService;
    }

    @PostMapping(PATH)
    @Operation(summary = "Check out my cart",
        description = """
            Takes the whole cart at today's prices and holds every item in the store that delivers to the address, \
            for a few minutes. Place the order with the returned id before expiresAt. A new checkout releases the \
            items of my previous one.""")
    @ApiResponse(responseCode = "201", description = "Every item is held until expiresAt")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED or MALFORMED_REQUEST",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "The caller is not a customer", content = @Content)
    @ApiResponse(responseCode = "409", description = """
        CART_EMPTY; STORE_CLOSED with opensAt; CART_FOR_ANOTHER_STORE with cartStoreId and servingStoreId; \
        NO_LONGER_SOLD with productIds; ABOVE_MAX_PER_ORDER with products; OUT_OF_STOCK with shortages, each with \
        productId, requested and available; CHECKOUT_IN_PROGRESS when another checkout of mine started at the same \
        moment; STORE_BUSY with a Retry-After header when the store has more orders than its riders can deliver soon. \
        Nothing is held after any of these.""",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "422", description = "NOT_SERVICEABLE: no store delivers to the address",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> startCheckout(Principal principal, @Valid @RequestBody StartCheckoutRequest request) {
        return checkoutService.startCheckout(request.toCommand(accountId(principal))).fold(
                checkout -> ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                        .body(CheckoutResponse.of(checkout)),
                CheckoutController::problem);
    }

    /** The access token's subject is the account id. */
    private static AccountId accountId(Principal principal) {
        return new AccountId(UUID.fromString(principal.getName()));
    }

    private static ResponseEntity<?> problem(CheckoutFailure failure) {
        if (failure instanceof CheckoutFailure.NotServiceable) {
            return Problems.of(HttpStatus.UNPROCESSABLE_ENTITY, "NOT_SERVICEABLE", "No store delivers to this address");
        }
        if (failure instanceof CheckoutFailure.StoreClosed closed) {
            return Problems.of(HttpStatus.CONFLICT, "STORE_CLOSED", "The store that delivers here is closed now",
                    Map.of("opensAt", closed.opensAt()));
        }
        if (failure instanceof CheckoutFailure.CartEmpty) {
            return Problems.of(HttpStatus.CONFLICT, "CART_EMPTY", "The cart has no items");
        }
        if (failure instanceof CheckoutFailure.CartForAnotherStore other) {
            return Problems.of(HttpStatus.CONFLICT, "CART_FOR_ANOTHER_STORE",
                    "The cart is for another store than the one that delivers to this address",
                    Map.of("cartStoreId", other.cartStoreId().value(), "servingStoreId", other.servingStoreId().value()));
        }
        if (failure instanceof CheckoutFailure.NoLongerSold gone) {
            return Problems.of(HttpStatus.CONFLICT, "NO_LONGER_SOLD", "Some products in the cart are no longer sold",
                    Map.of("productIds", gone.productIds().stream().map(id -> id.value()).toList()));
        }
        if (failure instanceof CheckoutFailure.AboveMaxPerOrder above) {
            return Problems.of(HttpStatus.CONFLICT, "ABOVE_MAX_PER_ORDER",
                    "The cart has more of some products than one order may have",
                    Map.of("products", above.products().stream()
                            .map(limit -> new ProductLimit(limit.productId().value(), limit.quantity(),
                                    limit.maxPerOrder()))
                            .toList()));
        }
        if (failure instanceof CheckoutFailure.OutOfStock outOfStock) {
            return Problems.of(HttpStatus.CONFLICT, "OUT_OF_STOCK", "The store has too few of some products",
                    Map.of("shortages", outOfStock.shortages().stream()
                            .map(shortage -> new Shortage(shortage.productId().value(), shortage.requested(),
                                    shortage.available()))
                            .toList()));
        }
        if (failure instanceof CheckoutFailure.StoreBusy) {
            return ResponseEntity.status(HttpStatus.CONFLICT).header(HttpHeaders.RETRY_AFTER, STORE_BUSY_RETRY_AFTER)
                    .body(Problems.of(HttpStatus.CONFLICT, "STORE_BUSY",
                            "The store has more orders than it can deliver soon; try again in a few minutes")
                            .getBody());
        }
        if (failure instanceof CheckoutFailure.CheckoutInProgress) {
            return Problems.of(HttpStatus.CONFLICT, "CHECKOUT_IN_PROGRESS",
                    "Another checkout of this customer started at the same moment");
        }
        throw new IllegalStateException("No response defined for " + failure.getClass().getName());
    }

    public record ProductLimit(UUID productId, int quantity, int maxPerOrder) {
    }

    public record Shortage(UUID productId, int requested, int available) {
    }
}