package com.example.shop.api;

import com.example.shop.model.Order;
import com.example.shop.model.OrderStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Contract-first style (as produced by openapi-generator): the mappings live on the interface,
 * the controller only implements it.
 */
@Tag(name = "Orders")
@RequestMapping("/api/orders")
public interface OrderApi {

    @GetMapping("/{orderId}")
    @Operation(summary = "Get an order", operationId = "getOrder")
    Order get(@PathVariable("orderId") String orderId);

    @PatchMapping("/{orderId}/status")
    Order changeStatus(@PathVariable("orderId") String orderId, @RequestParam("status") OrderStatus status);
}
