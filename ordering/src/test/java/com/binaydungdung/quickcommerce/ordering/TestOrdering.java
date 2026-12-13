package com.binaydungdung.quickcommerce.ordering;

import com.binaydungdung.quickcommerce.cart.api.CartItemDetails;
import com.binaydungdung.quickcommerce.cart.api.ItemAvailability;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.DeliveryAddress;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Values shared by the ordering tests. */
public final class TestOrdering {

    public static final Instant NOW = Instant.parse("2026-12-05T04:30:00Z");
    public static final DeliveryAddress HOME =
            new DeliveryAddress("Flat 4B, 12th Main, Indiranagar, Bengaluru", new GeoPoint(12.9716, 77.6412));

    private TestOrdering() {
    }

    public static AccountId newAccountId() {
        return new AccountId(UUID.randomUUID());
    }

    public static StoreId newStoreId() {
        return new StoreId(UUID.randomUUID());
    }

    public static ProductId newProductId() {
        return new ProductId(UUID.randomUUID());
    }

    public static Money rupees(String amount) {
        return Money.inr(new BigDecimal(amount));
    }

    /** A cart item still sold, at the price it had when added, as the cart would return it. */
    public static CartItemDetails cartItem(String name, int quantity, String price) {
        Money money = rupees(price);
        return new CartItemDetails(newProductId(), name, "500 ml", quantity, 5, money, money,
                money.multiply(quantity), ItemAvailability.IN_STOCK);
    }
}