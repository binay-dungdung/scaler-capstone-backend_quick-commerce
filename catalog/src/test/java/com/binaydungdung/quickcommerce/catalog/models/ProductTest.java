package com.binaydungdung.quickcommerce.catalog.models;

import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Currency;

import static com.binaydungdung.quickcommerce.catalog.TestCatalog.NOW;
import static com.binaydungdung.quickcommerce.catalog.TestCatalog.rupees;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductTest {

    private static final Category MILK =
            Category.subcategoryOf(Category.topLevel("Dairy, Bread and Eggs", NOW), "Milk", NOW);

    @Test
    void createShouldBeActiveWithPricesAndLimit() {
        Product product = Product.create(" Amul Taaza Toned Milk ", " Amul ", " Keep refrigerated. ", " 500 ml ",
                MILK, rupees("29"), rupees("27.50"), 5, NOW);

        assertThat(product.getId()).isNotNull();
        assertThat(product.getName()).isEqualTo("Amul Taaza Toned Milk");
        assertThat(product.getBrand()).isEqualTo("Amul");
        assertThat(product.getDescription()).isEqualTo("Keep refrigerated.");
        assertThat(product.getPackSize()).isEqualTo("500 ml");
        assertThat(product.getCategoryId()).isEqualTo(MILK.getId());
        assertThat(product.mrp()).isEqualTo(rupees("29.00"));
        assertThat(product.price()).isEqualTo(rupees("27.50"));
        assertThat(product.getMaxPerOrder()).isEqualTo(5);
        assertThat(product.isActive()).isTrue();
        assertThat(product.getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    void createWhenBrandAndDescriptionAreBlankShouldStoreNone() {
        Product product = Product.create("Toned Milk", " ", "", "500 ml", MILK, rupees("29"), rupees("29"), 5, NOW);

        assertThat(product.getBrand()).isNull();
        assertThat(product.getDescription()).isNull();
    }

    @Test
    void createWhenPriceExceedsMrpShouldThrowException() {
        assertThat(Product.create("Milk", null, null, "500 ml", MILK, rupees("29"), rupees("29"), 5, NOW).price())
                .isEqualTo(rupees("29"));
        assertThatThrownBy(() -> Product.create("Milk", null, null, "500 ml", MILK, rupees("29"), rupees("29.01"), 5,
                NOW)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void isAboveMrpWhenScalesDifferShouldCompareAmounts() {
        assertThat(Product.isAboveMrp(rupees("29.01"), rupees("29"))).isTrue();
        assertThat(Product.isAboveMrp(rupees("29.00"), rupees("29"))).isFalse();
        assertThat(Product.isAboveMrp(rupees("1"), rupees("29"))).isFalse();
    }

    @Test
    void createWhenPriceIsNotPositiveShouldThrowException() {
        assertThatThrownBy(() -> Product.create("Milk", null, null, "500 ml", MILK, rupees("29"), rupees("0"), 5, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void createWhenCurrenciesDifferShouldThrowException() {
        Money dollars = new Money(new BigDecimal("1.00"), Currency.getInstance("USD"));

        assertThatThrownBy(() -> Product.create("Milk", null, null, "500 ml", MILK, rupees("29"), dollars, 5, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Product.isAboveMrp(dollars, rupees("29")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void createWhenLimitPerOrderOutsideOneToFiftyShouldThrowException() {
        assertThatThrownBy(() -> Product.create("Milk", null, null, "500 ml", MILK, rupees("29"), rupees("27"), 0,
                NOW)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Product.create("Milk", null, null, "500 ml", MILK, rupees("29"), rupees("27"), 51,
                NOW)).isInstanceOf(IllegalArgumentException.class);
        assertThat(Product.create("Milk", null, null, "500 ml", MILK, rupees("29"), rupees("27"), 50, NOW)
                .getMaxPerOrder()).isEqualTo(50);
    }

    @Test
    void createWhenNameOrPackSizeMissingOrTextTooLongShouldThrowException() {
        assertThatThrownBy(() -> Product.create(" ", null, null, "500 ml", MILK, rupees("29"), rupees("27"), 5, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Product.create("Milk", null, null, null, MILK, rupees("29"), rupees("27"), 5, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Product.create("Milk", "x".repeat(101), null, "500 ml", MILK, rupees("29"),
                rupees("27"), 5, NOW)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Product.create("Milk", null, "x".repeat(2001), "500 ml", MILK, rupees("29"),
                rupees("27"), 5, NOW)).isInstanceOf(IllegalArgumentException.class);
    }
}