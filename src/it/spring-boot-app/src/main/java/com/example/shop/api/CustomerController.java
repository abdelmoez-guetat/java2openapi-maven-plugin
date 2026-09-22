package com.example.shop.api;

import com.example.shop.model.Customer;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/customers")
public class CustomerController extends CrudController<Customer, Long> {

    @Override
    protected Customer load(Long id) {
        return new Customer(id, "jane@example.com", "Jane");
    }
}
