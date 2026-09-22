package io.github.tools.openapi;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import org.apache.maven.plugin.logging.Log;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static io.github.tools.openapi.AnnotationSupport.attribute;
import static io.github.tools.openapi.AnnotationSupport.bool;
import static io.github.tools.openapi.AnnotationSupport.endpointCandidates;
import static io.github.tools.openapi.AnnotationSupport.find;
import static io.github.tools.openapi.AnnotationSupport.findAnnotatedDeclaration;
import static io.github.tools.openapi.AnnotationSupport.findInHierarchy;
import static io.github.tools.openapi.AnnotationSupport.findMeta;
import static io.github.tools.openapi.AnnotationSupport.isConcrete;
import static io.github.tools.openapi.AnnotationSupport.string;
import static io.github.tools.openapi.AnnotationSupport.strings;

/**
 * Spring MVC / WebFlux annotated controllers. Mapping annotations are also inherited from
 * superclasses and implemented interfaces (e.g. interfaces produced by openapi-generator).
 */
public class SpringMvcScanner extends AbstractAnnotationScanner {

    private static final String WEB = "org.springframework.web.bind.annotation.";
    private static final String CONTROLLER = "org.springframework.stereotype.Controller";
    private static final String REST_CONTROLLER = WEB + "RestController";
    private static final String REQUEST_MAPPING = WEB + "RequestMapping";
    private static final String GET_MAPPING = WEB + "GetMapping";
    private static final String POST_MAPPING = WEB + "PostMapping";
    private static final String PUT_MAPPING = WEB + "PutMapping";
    private static final String DELETE_MAPPING = WEB + "DeleteMapping";
    private static final String PATCH_MAPPING = WEB + "PatchMapping";
    private static final String[] MAPPINGS = {
            GET_MAPPING, POST_MAPPING, PUT_MAPPING, DELETE_MAPPING, PATCH_MAPPING, REQUEST_MAPPING};

    private static final String PATH_VARIABLE = WEB + "PathVariable";
    private static final String REQUEST_PARAM = WEB + "RequestParam";
    private static final String REQUEST_HEADER = WEB + "RequestHeader";
    private static final String COOKIE_VALUE = WEB + "CookieValue";
    private static final String REQUEST_BODY = WEB + "RequestBody";
    private static final String REQUEST_PART = WEB + "RequestPart";
    private static final String RESPONSE_STATUS = WEB + "ResponseStatus";

    /** Spring's {@code ValueConstants.DEFAULT_NONE}: "no default value". */
    private static final String DEFAULT_NONE = "\n\t\t\n\t\t\n\uE000\uE001\uE002\n\t\t\t\t\n";

    private static final Set<String> RESPONSE_WRAPPERS = Set.of(
            "org.springframework.http.ResponseEntity",
            "org.springframework.http.HttpEntity",
            "org.springframework.web.context.request.async.DeferredResult",
            "org.springframework.web.context.request.async.WebAsyncTask",
            "org.springframework.util.concurrent.ListenableFuture",
            "java.util.Optional",
            "java.util.concurrent.Callable",
            "java.util.concurrent.CompletableFuture",
            "java.util.concurrent.CompletionStage",
            "java.util.concurrent.Future",
            "reactor.core.publisher.Mono");
    private static final String FLUX = "reactor.core.publisher.Flux";
    private static final String OPTIONAL = "java.util.Optional";

    public SpringMvcScanner() {
        this(false, null);
    }

    public SpringMvcScanner(boolean openapi31, Log log) {
        super(openapi31, log);
    }

    @Override
    public boolean supports(Class<?> clazz) {
        return isConcrete(clazz)
                && (findMeta(clazz, CONTROLLER) != null || findInHierarchy(clazz, REQUEST_MAPPING) != null);
    }

    @Override
    protected void scanClass(Class<?> type, OpenAPI openAPI) {
        Annotation classMapping = findInHierarchy(type, REQUEST_MAPPING);
        List<String> classPaths = paths(classMapping);
        String[] classProduces = strings(classMapping, "produces");
        String[] classConsumes = strings(classMapping, "consumes");
        String tag = tagFor(type, "Controller", openAPI);

        for (Method implementation : endpointCandidates(type)) {
            Method declaration = findAnnotatedDeclaration(type, implementation, SpringMvcScanner::isMapped);
            if (declaration == null) {
                continue;
            }
            Annotation mapping = mapping(declaration);
            String[] produces = orDefault(strings(mapping, "produces"), orDefault(classProduces, APPLICATION_JSON));
            String[] consumes = orDefault(strings(mapping, "consumes"), orDefault(classConsumes, APPLICATION_JSON));

            for (String classPath : classPaths) {
                for (String methodPath : paths(mapping)) {
                    String path = PathSupport.combine(classPath, methodPath);
                    for (String httpMethod : httpMethods(mapping)) {
                        if (hasOperation(openAPI, path, httpMethod)) {
                            continue;
                        }
                        Operation operation = createOperation(type, declaration, implementation, tag,
                                produces, consumes, openAPI);
                        if (operation != null) {
                            putOperation(openAPI, path, httpMethod, operation);
                        }
                    }
                }
            }
        }
    }

    private Operation createOperation(Class<?> type, Method declaration, Method implementation, String tag,
                                      String[] produces, String[] consumes, OpenAPI openAPI) {
        Operation operation = newOperation(type, declaration, implementation, tag);
        if (operation == null) {
            return null;
        }

        java.lang.reflect.Parameter[] parameters = declaration.getParameters();
        Type[] types = implementation.getGenericParameterTypes();
        FormBuilder multipart = new FormBuilder(this);

        for (int i = 0; i < parameters.length; i++) {
            java.lang.reflect.Parameter source = parameters[i];
            if (isHidden(source) || isHidden(implementation.getParameters()[i])) {
                continue;
            }
            Type rawType = resolveMember(types.length == parameters.length ? types[i] : source.getParameterizedType(),
                    type, implementation.getDeclaringClass());
            boolean optional = isWrapper(rawType, OPTIONAL);
            Type valueType = optional ? unwrap(rawType, Set.of(OPTIONAL)) : rawType;
            boolean isMap = Map.class.isAssignableFrom(rawClassOrObject(valueType));

            Annotation annotation;
            Parameter parameter = null;
            if ((annotation = find(source, PATH_VARIABLE)) != null) {
                if (!isMap) {
                    parameter = parameter("path", name(annotation, source), true, valueType, source, openAPI);
                }
            } else if ((annotation = find(source, REQUEST_PARAM)) != null) {
                if (isMultipartFile(valueType)) {
                    multipart.add(name(annotation, source), schemaFor(valueType, openAPI), isRequired(annotation, optional));
                } else if (!isMap) {
                    parameter = parameter("query", name(annotation, source), isRequired(annotation, optional),
                            valueType, source, openAPI);
                }
            } else if ((annotation = find(source, REQUEST_HEADER)) != null) {
                if (!isMap && !isWrapper(valueType, "org.springframework.http.HttpHeaders")) {
                    parameter = parameter("header", name(annotation, source), isRequired(annotation, optional),
                            valueType, source, openAPI);
                }
            } else if ((annotation = find(source, COOKIE_VALUE)) != null) {
                parameter = parameter("cookie", name(annotation, source), isRequired(annotation, optional),
                        valueType, source, openAPI);
            } else if ((annotation = find(source, REQUEST_PART)) != null) {
                multipart.add(name(annotation, source), schemaFor(valueType, openAPI), isRequired(annotation, optional));
            } else if ((annotation = find(source, REQUEST_BODY)) != null) {
                boolean required = bool(annotation, "required", true) && !optional;
                operation.setRequestBody(requestBody(schemaFor(valueType, openAPI), consumes, required));
            }
            if (parameter != null) {
                operation.addParametersItem(parameter);
            }
        }
        if (!multipart.isEmpty()) {
            operation.setRequestBody(requestBody(multipart.schema(), new String[]{MULTIPART_FORM_DATA}, true));
        }

        Type returnType = resolveMember(implementation.getGenericReturnType(), type, implementation.getDeclaringClass());
        boolean streaming = isWrapper(returnType, FLUX);
        Type bodyType = unwrap(streaming ? unwrap(returnType, Set.of(FLUX)) : returnType, RESPONSE_WRAPPERS);
        if (streaming) {
            bodyType = listOf(bodyType);
        }
        Schema<?> body = schemaFor(bodyType, openAPI);
        operation.setResponses(responses(declaration, implementation, responseCode(type, declaration, implementation),
                body, produces, openAPI));
        return operation;
    }

    /** {@code @ResponseStatus} on the method or class, else 200 (Spring's default, also for void). */
    private static String responseCode(Class<?> type, Method declaration, Method implementation) {
        Annotation status = firstNonNull(find(implementation, RESPONSE_STATUS), find(declaration, RESPONSE_STATUS),
                findInHierarchy(type, RESPONSE_STATUS));
        if (status == null) {
            return "200";
        }
        // code and value are @AliasFor each other, which only Spring itself resolves; both default to 500.
        for (String attribute : new String[]{"code", "value"}) {
            Object httpStatus = attribute(status, attribute);
            if (httpStatus instanceof Enum<?> e && !"INTERNAL_SERVER_ERROR".equals(e.name())) {
                return statusValue(e);
            }
        }
        return "500";
    }

    private static String statusValue(Enum<?> httpStatus) {
        try {
            return String.valueOf(httpStatus.getClass().getMethod("value").invoke(httpStatus));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "200";
        }
    }

    private static boolean isRequired(Annotation annotation, boolean optional) {
        Object defaultValue = attribute(annotation, "defaultValue");
        boolean hasDefault = defaultValue instanceof String s && !DEFAULT_NONE.equals(s);
        return bool(annotation, "required", true) && !hasDefault && !optional;
    }

    private static String name(Annotation annotation, java.lang.reflect.Parameter source) {
        String name = string(annotation, "name", "value");
        return name != null ? name : source.getName();
    }

    private boolean isMultipartFile(Type type) {
        Class<?> raw = rawClassOrObject(type);
        Class<?> element = raw.isArray() ? raw.getComponentType() : raw;
        if (List.class.isAssignableFrom(raw) && type instanceof java.lang.reflect.ParameterizedType pt) {
            element = rawClassOrObject(pt.getActualTypeArguments()[0]);
        }
        return isAnyOf(element, Set.of("org.springframework.web.multipart.MultipartFile",
                "org.springframework.http.codec.multipart.FilePart"));
    }

    private static Class<?> rawClassOrObject(Type type) {
        Class<?> raw = rawClass(type);
        return raw != null ? raw : Object.class;
    }

    private static boolean isMapped(Method method) {
        return mapping(method) != null;
    }

    private static Annotation mapping(Method method) {
        return find(method, MAPPINGS);
    }

    private static List<String> paths(Annotation mapping) {
        String[] paths = strings(mapping, "path", "value");
        return paths.length > 0 ? Arrays.asList(paths) : List.of("");
    }

    private static List<String> httpMethods(Annotation mapping) {
        String type = mapping.annotationType().getName();
        switch (type) {
            case GET_MAPPING: return List.of("GET");
            case POST_MAPPING: return List.of("POST");
            case PUT_MAPPING: return List.of("PUT");
            case DELETE_MAPPING: return List.of("DELETE");
            case PATCH_MAPPING: return List.of("PATCH");
            default: break;
        }
        List<String> methods = new ArrayList<>();
        if (attribute(mapping, "method") instanceof Object[] values) {
            for (Object value : values) {
                methods.add(value.toString());
            }
        }
        return methods.isEmpty() ? List.of("GET") : methods;
    }
}
