package com.ecommerce.product.DTO;

import java.math.BigDecimal;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record ProductRequest(

                @NotBlank(message = "Product name cannot be empty") String name,

                @NotNull(message = "Product price is required") @Positive(message = "Product price must be greater than zero") BigDecimal price

) {
}