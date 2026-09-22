package io.github.tools.openapi;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PathSupportTest {

    @Test
    void joinsSegmentsWithSingleSlashes() {
        assertThat(PathSupport.combine("api/", "/users/", "{id}")).isEqualTo("/api/users/{id}");
        assertThat(PathSupport.combine("/api//v1", "")).isEqualTo("/api/v1");
        assertThat(PathSupport.combine("", null, "  ")).isEqualTo("/");
    }

    @Test
    void stripsRegexFromTemplates() {
        assertThat(PathSupport.combine("/items/{id:\\d+}")).isEqualTo("/items/{id}");
        assertThat(PathSupport.combine("books", "{isbn: [0-9-]+}/x")).isEqualTo("/books/{isbn}/x");
        assertThat(PathSupport.combine("/codes/{code:[A-Z]{3}}")).isEqualTo("/codes/{code}");
        assertThat(PathSupport.combine("/files/{*path}")).isEqualTo("/files/{path}");
    }
}
