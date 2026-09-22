package com.example.shop.model;

import java.time.OffsetDateTime;
import java.util.List;

public record Order(String id, OrderStatus status, OffsetDateTime createdAt, List<Long> productIds) {
}
