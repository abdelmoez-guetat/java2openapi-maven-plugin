package io.github.tools.openapi;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.media.Schema;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Final pass over the assembled model so the generated file is stable from one build to the next
 * (paths and schemas sorted by name) and valid (operationIds unique, as code generators require).
 */
final class OpenApiPostProcessor {

    private OpenApiPostProcessor() {
    }

    static void process(OpenAPI openAPI) {
        if (openAPI.getPaths() != null) {
            Paths sorted = new Paths();
            new TreeMap<>(openAPI.getPaths()).forEach(sorted::addPathItem);
            sorted.setExtensions(openAPI.getPaths().getExtensions());
            openAPI.setPaths(sorted);
            makeOperationIdsUnique(sorted);
        }
        if (openAPI.getComponents() != null && openAPI.getComponents().getSchemas() != null) {
            Map<String, Schema> schemas = new LinkedHashMap<>(new TreeMap<>(openAPI.getComponents().getSchemas()));
            openAPI.getComponents().setSchemas(schemas);
        }
    }

    /** Duplicates get a numeric suffix (getById, getById_1, ...), in path order. */
    private static void makeOperationIdsUnique(Paths paths) {
        Set<String> used = new HashSet<>();
        for (PathItem item : paths.values()) {
            for (Operation operation : item.readOperations()) {
                String id = operation.getOperationId();
                if (id == null) {
                    continue;
                }
                String unique = id;
                for (int i = 1; !used.add(unique); i++) {
                    unique = id + "_" + i;
                }
                operation.setOperationId(unique);
            }
        }
    }
}
