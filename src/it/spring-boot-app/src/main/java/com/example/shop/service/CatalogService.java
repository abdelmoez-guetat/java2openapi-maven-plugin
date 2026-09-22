package com.example.shop.service;

import com.example.shop.model.NewProduct;
import com.example.shop.model.Product;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** In-memory store. A plain @Service: the plugin must not turn it into endpoints. */
@Service
public class CatalogService {

    private final Map<Long, Product> products = new ConcurrentHashMap<>();
    private final AtomicLong ids = new AtomicLong();

    public List<Product> findAll() {
        return new ArrayList<>(products.values());
    }

    public Optional<Product> find(long id) {
        return Optional.ofNullable(products.get(id));
    }

    public Product save(long id, NewProduct p) {
        Product product = new Product(id, p.name(), p.price(), p.category(), p.tags());
        products.put(id, product);
        return product;
    }

    public Product create(NewProduct p) {
        return save(ids.incrementAndGet(), p);
    }

    public void delete(long id) {
        products.remove(id);
    }
}
