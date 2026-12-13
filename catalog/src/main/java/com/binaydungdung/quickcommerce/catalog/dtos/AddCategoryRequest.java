package com.binaydungdung.quickcommerce.catalog.dtos;

import com.binaydungdung.quickcommerce.catalog.api.AddCategoryCommand;
import com.binaydungdung.quickcommerce.catalog.api.CategoryId;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record AddCategoryRequest(
        @Schema(requiredMode = REQUIRED, example = "Milk")
        @NotBlank @Size(max = 100) String name,
        @Schema(description = "A top-level category to add this one under; leave out for a top-level category")
        UUID parentId
) {

    public AddCategoryCommand toCommand() {
        return new AddCategoryCommand(name, parentId == null ? null : new CategoryId(parentId));
    }
}