package io.github.tools.openapi;

import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.type.TypeFactory;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.core.converter.ResolvedSchema;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.SpecVersion;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.tags.Tag;
import org.apache.maven.plugin.logging.Log;

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static io.github.tools.openapi.AnnotationSupport.bool;
import static io.github.tools.openapi.AnnotationSupport.find;
import static io.github.tools.openapi.AnnotationSupport.findInHierarchy;
import static io.github.tools.openapi.AnnotationSupport.has;
import static io.github.tools.openapi.AnnotationSupport.nested;
import static io.github.tools.openapi.AnnotationSupport.nestedArray;
import static io.github.tools.openapi.AnnotationSupport.string;
import static io.github.tools.openapi.AnnotationSupport.strings;
import static io.github.tools.openapi.AnnotationSupport.type;

/**
 * Behaviour shared by the framework scanners: swagger annotation support, schema resolution,
 * response building and PathItem bookkeeping. Subclasses only translate framework annotations.
 */
abstract class AbstractAnnotationScanner implements OpenApiScanner {

    static final String APPLICATION_JSON = "application/json";
    static final String MULTIPART_FORM_DATA = "multipart/form-data";
    static final String FORM_URLENCODED = "application/x-www-form-urlencoded";

    private static final String SWAGGER = "io.swagger.v3.oas.annotations.";
    static final String SWAGGER_OPERATION = SWAGGER + "Operation";
    static final String SWAGGER_HIDDEN = SWAGGER + "Hidden";
    static final String SWAGGER_PARAMETER = SWAGGER + "Parameter";
    static final String SWAGGER_TAG = SWAGGER + "tags.Tag";
    static final String SWAGGER_TAGS = SWAGGER + "tags.Tags";
    static final String SWAGGER_API_RESPONSE = SWAGGER + "responses.ApiResponse";
    static final String SWAGGER_API_RESPONSES = SWAGGER + "responses.ApiResponses";

    /** Types serialised as raw bytes, matched against the whole type hierarchy. */
    private static final Set<String> BINARY_TYPES = Set.of(
            "java.io.File",
            "java.io.InputStream",
            "org.springframework.core.io.Resource",
            "org.springframework.web.multipart.MultipartFile",
            "org.springframework.http.codec.multipart.FilePart",
            "org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody",
            "jakarta.ws.rs.core.StreamingOutput",
            "javax.ws.rs.core.StreamingOutput",
            "jakarta.servlet.http.Part",
            "javax.servlet.http.Part");

    private final ModelConverters converters;
    private final boolean openapi31;
    protected final Log log;

    protected AbstractAnnotationScanner(boolean openapi31, Log log) {
        this.openapi31 = openapi31;
        this.converters = new ModelConverters(openapi31);
        this.log = log;
    }

    @Override
    public final void scan(Set<Class<?>> classes, OpenAPI openAPI, ClassLoader classLoader) {
        if (classes == null || classes.isEmpty()) {
            return;
        }
        if (openAPI.getComponents() == null) {
            openAPI.setComponents(new Components());
        }
        if (openAPI.getPaths() == null) {
            openAPI.setPaths(new Paths());
        }

        List<Class<?>> sorted = new ArrayList<>(classes);
        sorted.sort(Comparator.comparing(Class::getName));

        Thread thread = Thread.currentThread();
        ClassLoader original = thread.getContextClassLoader();
        try {
            if (classLoader != null) {
                thread.setContextClassLoader(classLoader);
            }
            beforeScan(sorted, openAPI);
            for (Class<?> type : sorted) {
                try {
                    if (supports(type)) {
                        scanClass(type, openAPI);
                    }
                } catch (LinkageError e) {
                    warn("Skipping " + type.getName() + ": a class it references is not on the classpath (" + e + ")");
                }
            }
        } finally {
            thread.setContextClassLoader(original);
        }
    }

    /** Hook called with every candidate class before endpoints are scanned. */
    protected void beforeScan(List<Class<?>> classes, OpenAPI openAPI) {
    }

    protected abstract void scanClass(Class<?> type, OpenAPI openAPI);

    // ------------------------------------------------------------------ operations

    /** A new operation carrying swagger / Java metadata, or null when the endpoint is hidden. */
    protected Operation newOperation(Class<?> type, Method declaration, Method implementation, String defaultTag) {
        if (has(type, SWAGGER_HIDDEN) || has(declaration, SWAGGER_HIDDEN) || has(implementation, SWAGGER_HIDDEN)) {
            return null;
        }
        Operation operation = new Operation().operationId(implementation.getName());

        Annotation swagger = firstNonNull(find(implementation, SWAGGER_OPERATION), find(declaration, SWAGGER_OPERATION));
        if (swagger != null) {
            if (bool(swagger, "hidden", false)) {
                return null;
            }
            String value;
            if ((value = string(swagger, "summary")) != null) {
                operation.setSummary(value);
            }
            if ((value = string(swagger, "description")) != null) {
                operation.setDescription(value);
            }
            if ((value = string(swagger, "operationId")) != null) {
                operation.setOperationId(value);
            }
            if (bool(swagger, "deprecated", false)) {
                operation.setDeprecated(true);
            }
            for (String tag : strings(swagger, "tags")) {
                if (!tag.isEmpty()) {
                    operation.addTagsItem(tag);
                }
            }
        }
        if (has(implementation, "java.lang.Deprecated") || has(declaration, "java.lang.Deprecated")
                || has(type, "java.lang.Deprecated")) {
            operation.setDeprecated(true);
        }
        if (operation.getTags() == null || operation.getTags().isEmpty()) {
            operation.addTagsItem(defaultTag);
        }
        return operation;
    }

    /** The class's swagger {@code @Tag} name, else its simple name without {@code suffix}. */
    protected String tagFor(Class<?> type, String suffix, OpenAPI openAPI) {
        Annotation tag = findInHierarchy(type, SWAGGER_TAG);
        if (tag == null) {
            Annotation[] tags = nestedArray(findInHierarchy(type, SWAGGER_TAGS), "value");
            tag = tags.length > 0 ? tags[0] : null;
        }
        String name = string(tag, "name");
        if (name != null) {
            String description = string(tag, "description");
            boolean known = openAPI.getTags() != null
                    && openAPI.getTags().stream().anyMatch(t -> name.equals(t.getName()));
            if (description != null && !known) {
                openAPI.addTagsItem(new Tag().name(name).description(description));
            }
            return name;
        }
        String simpleName = type.getSimpleName();
        if (simpleName.endsWith(suffix) && simpleName.length() > suffix.length()) {
            return simpleName.substring(0, simpleName.length() - suffix.length());
        }
        return simpleName;
    }

    /** Adds the operation unless the path already has one for that HTTP method. */
    protected static boolean putOperation(OpenAPI openAPI, String path, String httpMethod, Operation operation) {
        PathItem.HttpMethod method;
        try {
            method = PathItem.HttpMethod.valueOf(httpMethod.toUpperCase());
        } catch (IllegalArgumentException e) {
            return false;
        }
        PathItem item = openAPI.getPaths().computeIfAbsent(path, p -> new PathItem());
        if (item.readOperationsMap().containsKey(method)) {
            return false;
        }
        item.operation(method, operation);
        return true;
    }

    protected static boolean hasOperation(OpenAPI openAPI, String path, String httpMethod) {
        PathItem item = openAPI.getPaths().get(path);
        if (item == null) {
            return false;
        }
        try {
            return item.readOperationsMap().containsKey(PathItem.HttpMethod.valueOf(httpMethod.toUpperCase()));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ parameters & bodies

    /**
     * A parameter, with swagger {@code @Parameter} metadata from {@code source} applied.
     * Returns null when hidden.
     */
    protected Parameter parameter(String in, String name, boolean required, Type type,
                                  AnnotatedElement source, OpenAPI openAPI) {
        Annotation swagger = find(source, SWAGGER_PARAMETER);
        if (swagger != null && bool(swagger, "hidden", false)) {
            return null;
        }
        Parameter parameter = new Parameter().in(in).name(name).schema(schemaFor(type, openAPI));
        if (required || "path".equals(in) || (swagger != null && bool(swagger, "required", false))) {
            parameter.setRequired(true);
        }
        if (swagger != null) {
            String value;
            if ((value = string(swagger, "description")) != null) {
                parameter.setDescription(value);
            }
            if ((value = string(swagger, "example")) != null) {
                parameter.setExample(value);
            }
            if (bool(swagger, "deprecated", false)) {
                parameter.setDeprecated(true);
            }
        }
        return parameter;
    }

    protected static boolean isHidden(AnnotatedElement element) {
        return has(element, SWAGGER_HIDDEN) || bool(find(element, SWAGGER_PARAMETER), "hidden", false);
    }

    protected RequestBody requestBody(Schema<?> schema, String[] mediaTypes, boolean required) {
        RequestBody body = new RequestBody().content(content(schema, mediaTypes));
        if (required) {
            body.setRequired(true);
        }
        return body;
    }

    /** Collects named fields into one object schema (form and multipart bodies). */
    protected static final class FormBuilder {
        private final AbstractAnnotationScanner scanner;
        private Schema<?> schema;

        FormBuilder(AbstractAnnotationScanner scanner) {
            this.scanner = scanner;
        }

        void add(String name, Schema<?> property, boolean required) {
            if (schema == null) {
                schema = scanner.objectSchema();
            }
            schema.addProperty(name, property);
            if (required) {
                schema.addRequiredItem(name);
            }
        }

        boolean isEmpty() {
            return schema == null;
        }

        Schema<?> schema() {
            return schema;
        }
    }

    // ------------------------------------------------------------------ responses

    /**
     * Responses for an operation: the response inferred from the method signature, replaced by
     * swagger {@code @ApiResponse} declarations when they define a 2xx response themselves.
     *
     * @param body schema of the returned entity, or null when nothing is returned
     */
    protected ApiResponses responses(Method declaration, Method implementation, String defaultCode,
                                     Schema<?> body, String[] produces, OpenAPI openAPI) {
        Content inferredContent = body == null ? null : content(body, produces);
        ApiResponses responses = new ApiResponses();

        List<Annotation> declared = apiResponseAnnotations(implementation);
        if (declared.isEmpty()) {
            declared = apiResponseAnnotations(declaration);
        }
        boolean declares2xx = declared.stream().anyMatch(a -> responseCode(a).startsWith("2"));
        if (!declares2xx) {
            responses.addApiResponse(defaultCode,
                    new ApiResponse().description(describe(defaultCode)).content(inferredContent));
        }
        for (Annotation annotation : declared) {
            String code = responseCode(annotation);
            String description = string(annotation, "description");
            ApiResponse response = new ApiResponse().description(description != null ? description : describe(code));
            Content content = declaredContent(annotation, produces, openAPI);
            if (content == null && code.startsWith("2") && !"204".equals(code)) {
                content = inferredContent;
            }
            response.setContent(content);
            responses.addApiResponse(code, response);
        }
        return responses;
    }

    private static List<Annotation> apiResponseAnnotations(Method method) {
        List<Annotation> result = new ArrayList<>();
        Annotation single = find(method, SWAGGER_API_RESPONSE);
        if (single != null) {
            result.add(single);
        }
        result.addAll(Arrays.asList(nestedArray(find(method, SWAGGER_API_RESPONSES), "value")));
        result.addAll(Arrays.asList(nestedArray(find(method, SWAGGER_OPERATION), "responses")));
        return result;
    }

    private static String responseCode(Annotation apiResponse) {
        String code = string(apiResponse, "responseCode");
        return code != null ? code : "default";
    }

    private Content declaredContent(Annotation apiResponse, String[] produces, OpenAPI openAPI) {
        Annotation[] contents = nestedArray(apiResponse, "content");
        if (contents.length == 0) {
            return null;
        }
        Content result = new Content();
        for (Annotation content : contents) {
            Schema<?> schema = null;
            Class<?> implementation = type(nested(content, "schema"), "implementation");
            if (implementation != null && implementation != Void.class) {
                schema = schemaFor(implementation, openAPI);
            } else {
                Class<?> items = type(nested(nested(content, "array"), "schema"), "implementation");
                if (items != null && items != Void.class) {
                    schema = arraySchema(schemaFor(items, openAPI));
                }
            }
            String mediaType = string(content, "mediaType");
            for (String mt : mediaType != null ? new String[]{mediaType} : produces) {
                result.addMediaType(mt, new MediaType().schema(schema));
            }
        }
        return result;
    }

    static String describe(String code) {
        return switch (code) {
            case "200" -> "OK";
            case "201" -> "Created";
            case "202" -> "Accepted";
            case "204" -> "No Content";
            case "400" -> "Bad Request";
            case "401" -> "Unauthorized";
            case "403" -> "Forbidden";
            case "404" -> "Not Found";
            case "409" -> "Conflict";
            case "500" -> "Internal Server Error";
            case "default" -> "Default response";
            default -> "Response";
        };
    }

    // ------------------------------------------------------------------ schemas & types

    /** Schema for a Java type; object types become $refs registered in components. */
    protected Schema<?> schemaFor(Type type, OpenAPI openAPI) {
        if (type == null || isVoid(type)) {
            return null;
        }
        Class<?> raw = rawClass(type);
        if (raw != null && isAnyOf(raw, BINARY_TYPES)) {
            return typed(new Schema<>(), "string").format("binary");
        }
        if (raw != null && raw.isArray() && isAnyOf(raw.getComponentType(), BINARY_TYPES)) {
            return arraySchema(typed(new Schema<>(), "string").format("binary"));
        }
        try {
            ResolvedSchema resolved = converters.resolveAsResolvedSchema(new AnnotatedType(type).resolveAsRef(true));
            if (resolved == null) {
                return objectSchema();
            }
            if (resolved.referencedSchemas != null) {
                for (Map.Entry<String, Schema> entry : resolved.referencedSchemas.entrySet()) {
                    Map<String, Schema> known = openAPI.getComponents().getSchemas();
                    if (known == null || !known.containsKey(entry.getKey())) {
                        openAPI.getComponents().addSchemas(entry.getKey(), entry.getValue());
                    }
                }
            }
            return resolved.schema != null ? resolved.schema : objectSchema();
        } catch (RuntimeException e) {
            warn("Could not resolve a schema for " + type.getTypeName() + ": " + e);
            return objectSchema();
        }
    }

    protected Schema<?> objectSchema() {
        return typed(new Schema<>(), "object");
    }

    protected Schema<?> arraySchema(Schema<?> items) {
        Schema<?> array = typed(new Schema<>(), "array");
        array.setItems(items);
        return array;
    }

    private Schema<?> typed(Schema<?> schema, String type) {
        if (openapi31) {
            schema.specVersion(SpecVersion.V31);
            schema.setTypes(new LinkedHashSet<>(List.of(type)));
        } else {
            schema.setType(type);
        }
        return schema;
    }

    protected Content content(Schema<?> schema, String[] mediaTypes) {
        Content content = new Content();
        for (String mediaType : mediaTypes) {
            content.addMediaType(mediaType, new MediaType().schema(schema));
        }
        return content;
    }

    /** Strips wrapper types (e.g. ResponseEntity, Optional, CompletionStage) named in {@code wrappers}. */
    protected static Type unwrap(Type type, Set<String> wrappers) {
        for (int i = 0; i < 8; i++) {
            if (type instanceof ParameterizedType pt && pt.getRawType() instanceof Class<?> raw
                    && wrappers.contains(raw.getName()) && pt.getActualTypeArguments().length == 1) {
                type = pt.getActualTypeArguments()[0];
            } else if (type instanceof Class<?> c && wrappers.contains(c.getName())) {
                return Object.class; // raw wrapper: the body type is unknown
            } else if (type instanceof WildcardType wt) {
                type = wt.getUpperBounds().length > 0 ? wt.getUpperBounds()[0] : Object.class;
            } else {
                break;
            }
        }
        return type;
    }

    protected static boolean isWrapper(Type type, String wrapper) {
        Class<?> raw = rawClass(type);
        return raw != null && raw.getName().equals(wrapper);
    }

    /** Resolves type variables of members inherited from a generic base class or interface. */
    protected static Type resolveMember(Type type, Class<?> owner, Class<?> declaringClass) {
        if (!hasTypeVariable(type)) {
            return type;
        }
        try {
            TypeFactory factory = TypeFactory.defaultInstance();
            JavaType ownerType = factory.constructType(owner);
            JavaType declaring = owner.equals(declaringClass) ? ownerType : ownerType.findSuperType(declaringClass);
            return declaring == null ? type : factory.resolveMemberType(type, declaring.getBindings());
        } catch (RuntimeException e) {
            return type;
        }
    }

    private static boolean hasTypeVariable(Type type) {
        if (type instanceof TypeVariable<?>) {
            return true;
        }
        if (type instanceof ParameterizedType pt) {
            return Arrays.stream(pt.getActualTypeArguments()).anyMatch(AbstractAnnotationScanner::hasTypeVariable);
        }
        if (type instanceof GenericArrayType at) {
            return hasTypeVariable(at.getGenericComponentType());
        }
        if (type instanceof WildcardType wt) {
            return Arrays.stream(wt.getUpperBounds()).anyMatch(AbstractAnnotationScanner::hasTypeVariable);
        }
        return false;
    }

    /** {@code List<element>}, used for streaming types such as Flux. */
    protected static Type listOf(Type element) {
        return new ParameterizedType() {
            @Override
            public Type[] getActualTypeArguments() {
                return new Type[]{element};
            }

            @Override
            public Type getRawType() {
                return List.class;
            }

            @Override
            public Type getOwnerType() {
                return null;
            }

            @Override
            public String getTypeName() {
                return "java.util.List<" + element.getTypeName() + ">";
            }
        };
    }

    protected static boolean isVoid(Type type) {
        return type == void.class || type == Void.class;
    }

    protected static Class<?> rawClass(Type type) {
        if (type instanceof Class<?> c) {
            return c;
        }
        if (type instanceof ParameterizedType pt) {
            return rawClass(pt.getRawType());
        }
        if (type instanceof GenericArrayType at) {
            Class<?> component = rawClass(at.getGenericComponentType());
            return component == null ? Object[].class : component.arrayType();
        }
        if (type instanceof WildcardType wt) {
            return wt.getUpperBounds().length > 0 ? rawClass(wt.getUpperBounds()[0]) : Object.class;
        }
        if (type instanceof TypeVariable<?> tv) {
            return tv.getBounds().length > 0 ? rawClass(tv.getBounds()[0]) : Object.class;
        }
        if (type instanceof JavaType jt) {
            return jt.getRawClass();
        }
        return null;
    }

    /** Whether the class or any of its supertypes has one of the given names. */
    protected static boolean isAnyOf(Class<?> type, Set<String> names) {
        if (type == null) {
            return false;
        }
        for (Class<?> candidate : AnnotationSupport.hierarchy(type)) {
            if (names.contains(candidate.getName())) {
                return true;
            }
        }
        return false;
    }

    protected static String[] orDefault(String[] values, String... defaults) {
        return values != null && values.length > 0 ? values : defaults;
    }

    @SafeVarargs
    protected static <T> T firstNonNull(T... values) {
        for (T value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    protected void warn(String message) {
        if (log != null) {
            log.warn(message);
        }
    }
}
