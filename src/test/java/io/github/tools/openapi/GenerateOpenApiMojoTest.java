package io.github.tools.openapi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.tools.openapi.fixture.UserDto;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.core.util.Yaml;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class GenerateOpenApiMojoTest {

    @TempDir
    Path tempDir;

    private static final String FIXTURE_PACKAGE = UserDto.class.getPackageName();

    private GenerateOpenApiMojo mojo;

    @BeforeEach
    void setUp() throws Exception {
        mojo = new GenerateOpenApiMojo();

        File outputClassesDir = new File("target/test-classes");
        setField(mojo, "classesDirectory", outputClassesDir);
        setField(mojo, "outputDirectory", tempDir.toFile());
        setField(mojo, "openapiVersion", "3.0.3");
        setField(mojo, "title", "Test OpenAPI");
        setField(mojo, "version", "2.0.0");
        setField(mojo, "scanSpring", true);
        setField(mojo, "scanJaxRs", true);
    }

    @Test
    void testGenerateSpringAndJaxRsJson() throws Exception {
        setField(mojo, "outputFile", "openapi.json");
        setField(mojo, "format", "json");
        setField(mojo, "resourcePackages", new String[]{FIXTURE_PACKAGE});

        mojo.execute();

        Path generatedFile = tempDir.resolve("openapi.json");
        assertThat(generatedFile).exists();

        String jsonContent = Files.readString(generatedFile);
        ObjectMapper mapper = Json.mapper();
        JsonNode rootNode = mapper.readTree(jsonContent);

        assertThat(rootNode.get("openapi").asText()).isEqualTo("3.0.3");
        assertThat(rootNode.get("info").get("title").asText()).isEqualTo("Test OpenAPI");
        assertThat(rootNode.get("info").get("version").asText()).isEqualTo("2.0.0");

        JsonNode paths = rootNode.get("paths");
        assertThat(paths).isNotNull();

        // Check Spring Controller Path
        assertThat(paths.has("/api/users/{id}")).isTrue();
        JsonNode getUserOp = paths.get("/api/users/{id}").get("get");
        assertThat(getUserOp.get("summary").asText()).isEqualTo("Get user by ID");

        // Check JAX-RS Resource Path
        assertThat(paths.has("/api/v1/items/{itemId}")).isTrue();
        JsonNode getItemOp = paths.get("/api/v1/items/{itemId}").get("get");
        assertThat(getItemOp.get("summary").asText()).isEqualTo("Get item by ID");

        // Check Components Schemas
        JsonNode schemas = rootNode.get("components").get("schemas");
        assertThat(schemas.has("UserDto")).isTrue();
    }

    @Test
    void testGenerateYamlFormat() throws Exception {
        setField(mojo, "outputFile", "openapi.yaml");
        setField(mojo, "format", "yaml");
        setField(mojo, "resourcePackages", new String[]{FIXTURE_PACKAGE});

        mojo.execute();

        Path generatedFile = tempDir.resolve("openapi.yaml");
        assertThat(generatedFile).exists();

        String yamlContent = Files.readString(generatedFile);
        ObjectMapper mapper = Yaml.mapper();
        JsonNode rootNode = mapper.readTree(yamlContent);

        assertThat(rootNode.get("openapi").asText()).isEqualTo("3.0.3");
        assertThat(rootNode.get("paths").has("/api/users/{id}")).isTrue();
    }

    @Test
    void testScanOnlySpring() throws Exception {
        setField(mojo, "outputFile", "openapi.json");
        setField(mojo, "format", "json");
        setField(mojo, "scanSpring", true);
        setField(mojo, "scanJaxRs", false);
        setField(mojo, "resourcePackages", new String[]{FIXTURE_PACKAGE});

        mojo.execute();

        Path generatedFile = tempDir.resolve("openapi.json");
        String jsonContent = Files.readString(generatedFile);
        JsonNode rootNode = Json.mapper().readTree(jsonContent);

        JsonNode paths = rootNode.get("paths");
        assertThat(paths.has("/api/users/{id}")).isTrue();
        assertThat(paths.has("/api/v1/items/{itemId}")).isFalse();
    }

    @Test
    void testScanOnlyJaxRs() throws Exception {
        setField(mojo, "outputFile", "openapi.json");
        setField(mojo, "format", "json");
        setField(mojo, "scanSpring", false);
        setField(mojo, "scanJaxRs", true);
        setField(mojo, "resourcePackages", new String[]{FIXTURE_PACKAGE});

        mojo.execute();

        Path generatedFile = tempDir.resolve("openapi.json");
        String jsonContent = Files.readString(generatedFile);
        JsonNode rootNode = Json.mapper().readTree(jsonContent);

        JsonNode paths = rootNode.get("paths");
        assertThat(paths.has("/api/users/{id}")).isFalse();
        assertThat(paths.has("/api/v1/items/{itemId}")).isTrue();
    }

    private void setField(Object object, String fieldName, Object value) throws Exception {
        Field field = object.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(object, value);
    }
}
