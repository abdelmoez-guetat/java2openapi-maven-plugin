package com.example.shop.api;

import com.example.shop.model.Order;
import com.example.shop.model.OrderStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.List;

@RestController
public class OrderController implements OrderApi {

    @Override
    public Order get(String orderId) {
        return new Order(orderId, OrderStatus.PENDING, OffsetDateTime.now(), List.of());
    }

    @Override
    public Order changeStatus(String orderId, OrderStatus status) {
        return new Order(orderId, status, OffsetDateTime.now(), List.of());
    }
}
