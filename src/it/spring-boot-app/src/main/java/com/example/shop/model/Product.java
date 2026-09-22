package com.example.shop.model;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

@Schema(description = "A product of the catalogue")
public record Product(long id, String name, BigDecimal price, Category category, List<String> tags) {
}
