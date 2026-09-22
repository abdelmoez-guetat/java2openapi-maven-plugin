package com.example.shop.model;

import java.util.List;

/** Generic wrapper: the plugin must resolve PageResponse<Product> to a concrete schema. */
public record PageResponse<T>(List<T> items, int page, long total) {
}
