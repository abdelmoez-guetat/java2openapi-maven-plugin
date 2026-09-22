package com.example.shop.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

public record NewProduct(
        @NotBlank @Size(max = 80) String name,
        @NotNull @Positive BigDecimal price,
        @NotNull Category category,
        List<String> tags) {
}
