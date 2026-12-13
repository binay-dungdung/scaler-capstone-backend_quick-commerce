package com.binaydungdung.quickcommerce.cart.controllers;

import com.binaydungdung.quickcommerce.cart.api.CartFailure;
import com.binaydungdung.quickcommerce.cart.api.CartService;
import com.binaydungdung.quickcommerce.cart.dtos.CartResponse;
import com.binaydungdung.quickcommerce.cart.dtos.SetItemQuantityRequest;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.UUID;

/**
 * For customers; the server's security rules check the role. Every endpoint works on the caller's own cart, named by
 * the subject of their access token, so no request can name another customer's cart. Answers are never cached, since
 * they are one customer's data and change with every edit.
 */
@RestController
@Tag(name = "Cart")
public class CartController {

    public static final String CART_PATH = "/api/v1/cart";
    public static final String ITEM_PATH = "/api/v1/cart/items/{productId}";

    /** Every path of this controller, for the server's security rules. */
    public static final String[] ALL_PATHS = {CART_PATH, CART_PATH + "/**"};

    private final CartService cartService;

    public CartController(CartService cartService) {
        this.cartService = cartService;
    }

    @GetMapping(CART_PATH)
    @Operation(summary = "Get my cart",
        description = """
            Items in the order they were first added, with today's prices and how likely the store is to have each. \
            A customer with no cart gets an empty one with no store.""")
    @ApiResponse(responseCode = "200", description = "The cart")
    @ApiResponse(responseCode = "403", description = "The caller is not a customer", content = @Content)
    public ResponseEntity<CartResponse> getCart(Principal principal) {
        return ok(CartResponse.of(cartService.getCart(accountId(principal))));
    }

    @PutMapping(ITEM_PATH)
    @Operation(summary = "Add a product to my cart or change its quantity",
        description = """
            Sets the product's quantity; sending the same request twice gives the same cart. A store other than the \
            cart's moves the cart to that store and keeps its items.""")
    @ApiResponse(responseCode = "200", description = "The cart after the change")
    @ApiResponse(responseCode = "400", description = "VALIDATION_FAILED, MALFORMED_REQUEST, UNKNOWN_STORE, "
        + "UNKNOWN_PRODUCT or ABOVE_MAX_PER_ORDER",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    @ApiResponse(responseCode = "403", description = "The caller is not a customer", content = @Content)
    @ApiResponse(responseCode = "409", description = "CART_FULL: the cart already has 50 different products",
        content = @Content(mediaType = ApiDocs.PROBLEM_JSON, schema = @Schema(ref = ApiDocs.PROBLEM)))
    public ResponseEntity<?> setItemQuantity(Principal principal, @PathVariable UUID productId,
                                             @Valid @RequestBody SetItemQuantityRequest request) {
        return cartService.setItemQuantity(request.toCommand(accountId(principal), productId)).fold(
                cart -> ok(CartResponse.of(cart)),
                CartController::problem);
    }

    @DeleteMapping(ITEM_PATH)
    @Operation(summary = "Remove a product from my cart",
        description = "Removing a product that is not in the cart changes nothing and still answers with the cart.")
    @ApiResponse(responseCode = "200", description = "The cart after the change")
    @ApiResponse(responseCode = "403", description = "The caller is not a customer", content = @Content)
    public ResponseEntity<CartResponse> removeItem(Principal principal, @PathVariable UUID productId) {
        return ok(CartResponse.of(cartService.removeItem(accountId(principal), new ProductId(productId))));
    }

    @DeleteMapping(CART_PATH)
    @Operation(summary = "Empty my cart")
    @ApiResponse(responseCode = "204", description = "The cart is empty")
    @ApiResponse(responseCode = "403", description = "The caller is not a customer", content = @Content)
    public ResponseEntity<Void> emptyCart(Principal principal) {
        cartService.emptyCart(accountId(principal));
        return ResponseEntity.noContent().build();
    }

    private static ResponseEntity<CartResponse> ok(CartResponse cart) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(cart);
    }

    /** The access token's subject is the account id. */
    private static AccountId accountId(Principal principal) {
        return new AccountId(UUID.fromString(principal.getName()));
    }

    private static ResponseEntity<?> problem(CartFailure failure) {
        if (failure instanceof CartFailure.UnknownStore) {
            return Problems.of(HttpStatus.BAD_REQUEST, "UNKNOWN_STORE", "There is no active store with this id");
        }
        if (failure instanceof CartFailure.UnknownProduct) {
            return Problems.of(HttpStatus.BAD_REQUEST, "UNKNOWN_PRODUCT", "There is no active product with this id");
        }
        if (failure instanceof CartFailure.AboveMaxPerOrder above) {
            return Problems.of(HttpStatus.BAD_REQUEST, "ABOVE_MAX_PER_ORDER",
                    "At most " + above.maxPerOrder() + " of this product can be ordered at once");
        }
        if (failure instanceof CartFailure.CartFull full) {
            return Problems.of(HttpStatus.CONFLICT, "CART_FULL",
                    "The cart already has " + full.maxItems() + " different products");
        }
        throw new IllegalStateException("No response defined for " + failure.getClass().getName());
    }
}