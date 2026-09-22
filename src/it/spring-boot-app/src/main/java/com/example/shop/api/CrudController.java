package com.example.shop.api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.List;

/** Generic base controller: T and ID are resolved from the concrete subclass. */
public abstract class CrudController<T, ID> {

    @GetMapping
    public List<T> findAll() {
        return List.of();
    }

    @GetMapping("/{id}")
    public T findById(@PathVariable ID id) {
        return load(id);
    }

    protected abstract T load(ID id);
}
