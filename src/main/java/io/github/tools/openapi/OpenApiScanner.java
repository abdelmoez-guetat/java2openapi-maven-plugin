package io.github.tools.openapi;

import io.swagger.v3.oas.models.OpenAPI;
import java.util.Set;

public interface OpenApiScanner {
    boolean supports(Class<?> clazz);
    void scan(Set<Class<?>> classes, OpenAPI openAPI, ClassLoader classLoader);
}
