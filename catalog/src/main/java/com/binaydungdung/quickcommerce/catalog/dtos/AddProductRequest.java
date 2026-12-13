package com.binaydungdung.quickcommerce.catalog.dtos;

import com.binaydungdung.quickcommerce.catalog.api.AddProductCommand;
import com.binaydungdung.quickcommerce.catalog.api.CategoryId;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

/** Prices are in rupees with at most two decimals. */
public record AddProductRequest(
        @Schema(requiredMode = REQUIRED, example = "Amul Taaza Toned Milk")
        @NotBlank @Size(max = 150) String name,
        @Schema(example = "Amul")
        @Size(max = 100) String brand,
        @Schema(example = "Pasteurised toned milk. Keep refrigerated.")
        @Size(max = 2000) String description,
        @Schema(requiredMode = REQUIRED, example = "500 ml")
        @NotBlank @Size(max = 50) String packSize,
        @Schema(requiredMode = REQUIRED)
        @NotNull UUID categoryId,
        @Schema(requiredMode = REQUIRED, example = "29.00", description = "Maximum retail price printed on the pack")
        @NotNull @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal mrp,
        @Schema(requiredMode = REQUIRED, example = "27.00", description = "What customers pay; at most the MRP")
        @NotNull @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal price,
        @Schema(requiredMode = REQUIRED, example = "5", description = "Most units of this product in one order")
        @NotNull @Min(1) @Max(50) Integer maxPerOrder
) {

    public AddProductCommand toCommand() {
        return new AddProductCommand(name, brand, description, packSize, new CategoryId(categoryId), Money.inr(mrp),
                Money.inr(price), maxPerOrder);
    }
}