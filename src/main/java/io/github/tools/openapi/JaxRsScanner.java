package io.github.tools.openapi;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.parameters.Parameter;
import org.apache.maven.plugin.logging.Log;

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static io.github.tools.openapi.AnnotationSupport.endpointCandidates;
import static io.github.tools.openapi.AnnotationSupport.find;
import static io.github.tools.openapi.AnnotationSupport.findAnnotatedDeclaration;
import static io.github.tools.openapi.AnnotationSupport.findInHierarchy;
import static io.github.tools.openapi.AnnotationSupport.has;
import static io.github.tools.openapi.AnnotationSupport.hierarchy;
import static io.github.tools.openapi.AnnotationSupport.isConcrete;
import static io.github.tools.openapi.AnnotationSupport.string;
import static io.github.tools.openapi.AnnotationSupport.strings;

/**
 * JAX-RS root resources, for both {@code javax.ws.rs} and {@code jakarta.ws.rs}. Supports
 * annotations inherited from interfaces / superclasses (JAX-RS spec 3.6), sub-resource locators,
 * {@code @BeanParam} and the {@code @ApplicationPath} of an {@code Application} subclass.
 */
public class JaxRsScanner extends AbstractAnnotationScanner {

    private static final String[] PACKAGES = {"jakarta.ws.rs.", "javax.ws.rs."};

    private static final String[] PATH = names("Path");
    private static final String[] HTTP_METHOD = names("HttpMethod");
    private static final String[] PRODUCES = names("Produces");
    private static final String[] CONSUMES = names("Consumes");
    private static final String[] PATH_PARAM = names("PathParam");
    private static final String[] QUERY_PARAM = names("QueryParam");
    private static final String[] HEADER_PARAM = names("HeaderParam");
    private static final String[] COOKIE_PARAM = names("CookieParam");
    private static final String[] FORM_PARAM = names("FormParam");
    private static final String[] BEAN_PARAM = names("BeanParam");
    private static final String[] DEFAULT_VALUE = names("DefaultValue");
    private static final String[] APPLICATION_PATH = names("ApplicationPath");
    private static final String[] SUSPENDED = names("container.Suspended");
    private static final Set<String> APPLICATION = Set.of("jakarta.ws.rs.core.Application", "javax.ws.rs.core.Application");
    private static final Set<String> RESPONSE = Set.of("jakarta.ws.rs.core.Response", "javax.ws.rs.core.Response");
    private static final String JERSEY_FORM_DATA_PARAM = "org.glassfish.jersey.media.multipart.FormDataParam";

    private static final Set<String> RESPONSE_WRAPPERS = Set.of(
            "java.util.Optional",
            "java.util.concurrent.CompletableFuture",
            "java.util.concurrent.CompletionStage",
            "io.smallrye.mutiny.Uni");
    private static final String OPTIONAL = "java.util.Optional";
    private static final int MAX_SUB_RESOURCE_DEPTH = 8;

    private String applicationPath = "";

    public JaxRsScanner() {
        this(false, null);
    }

    public JaxRsScanner(boolean openapi31, Log log) {
        super(openapi31, log);
    }

    @Override
    public boolean supports(Class<?> clazz) {
        return isConcrete(clazz) && (findInHierarchy(clazz, PATH) != null || isApplication(clazz));
    }

    @Override
    protected void beforeScan(List<Class<?>> classes, OpenAPI openAPI) {
        applicationPath = "";
        for (Class<?> type : classes) {
            String path = isApplication(type) ? string(find(type, APPLICATION_PATH), "value") : null;
            if (path == null) {
                continue;
            }
            path = path.replaceAll("/\\*$", ""); // servlet-style "api/*"
            if (applicationPath.isEmpty()) {
                applicationPath = path;
            } else {
                warn("Several JAX-RS applications declare an @ApplicationPath; using \"" + applicationPath
                        + "\" and ignoring \"" + path + "\" from " + type.getName());
            }
        }
    }

    @Override
    protected void scanClass(Class<?> type, OpenAPI openAPI) {
        Annotation path = findInHierarchy(type, PATH);
        if (path == null) {
            return; // an Application subclass, already handled
        }
        Context root = new Context(
                PathSupport.combine(applicationPath, string(path, "value")),
                tagFor(type, "Resource", openAPI),
                orDefault(strings(findInHierarchy(type, PRODUCES), "value"), APPLICATION_JSON),
                orDefault(strings(findInHierarchy(type, CONSUMES), "value"), APPLICATION_JSON),
                List.of());
        Set<Class<?>> visiting = new HashSet<>();
        visiting.add(type);
        scanResource(type, root, openAPI, visiting, 0);
    }

    private record Context(String path, String tag, String[] produces, String[] consumes, List<Parameter> inherited) {
    }

    private void scanResource(Class<?> type, Context context, OpenAPI openAPI, Set<Class<?>> visiting, int depth) {
        for (Method implementation : endpointCandidates(type)) {
            if (!Modifier.isPublic(implementation.getModifiers())) {
                continue;
            }
            Method declaration = findAnnotatedDeclaration(type, implementation, JaxRsScanner::isResourceMethod);
            if (declaration == null) {
                continue;
            }
            String path = PathSupport.combine(context.path(), string(find(declaration, PATH), "value"));
            String[] produces = orDefault(strings(find(declaration, PRODUCES), "value"), context.produces());
            String[] consumes = orDefault(strings(find(declaration, CONSUMES), "value"), context.consumes());
            List<String> httpMethods = httpMethods(declaration);

            if (httpMethods.isEmpty()) {
                scanSubResource(type, declaration, implementation, path, produces, consumes, context, openAPI, visiting, depth);
                continue;
            }
            for (String httpMethod : httpMethods) {
                if (hasOperation(openAPI, path, httpMethod)) {
                    continue;
                }
                Operation operation = createOperation(type, declaration, implementation, context, produces, consumes, openAPI);
                if (operation != null) {
                    putOperation(openAPI, path, httpMethod, operation);
                }
            }
        }
    }

    /** A method with {@code @Path} but no HTTP method returns the resource handling the rest of the path. */
    private void scanSubResource(Class<?> owner, Method declaration, Method implementation, String path,
                                 String[] produces, String[] consumes, Context context, OpenAPI openAPI,
                                 Set<Class<?>> visiting, int depth) {
        Class<?> subResource = rawClass(resolveMember(implementation.getGenericReturnType(), owner,
                implementation.getDeclaringClass()));
        if (subResource == null || subResource == Object.class || subResource == Class.class
                || depth >= MAX_SUB_RESOURCE_DEPTH || !visiting.add(subResource)) {
            return;
        }
        try {
            OperationParts locator = new OperationParts();
            collectParameters(owner, declaration, implementation, consumes, locator, openAPI);
            List<Parameter> inherited = new ArrayList<>(context.inherited());
            inherited.addAll(locator.parameters);
            Context sub = new Context(path, context.tag(),
                    orDefault(strings(findInHierarchy(subResource, PRODUCES), "value"), produces),
                    orDefault(strings(findInHierarchy(subResource, CONSUMES), "value"), consumes),
                    inherited);
            scanResource(subResource, sub, openAPI, visiting, depth + 1);
        } finally {
            visiting.remove(subResource);
        }
    }

    private Operation createOperation(Class<?> type, Method declaration, Method implementation, Context context,
                                      String[] produces, String[] consumes, OpenAPI openAPI) {
        Operation operation = newOperation(type, declaration, implementation, context.tag());
        if (operation == null) {
            return null;
        }
        OperationParts parts = new OperationParts();
        collectParameters(type, declaration, implementation, consumes, parts, openAPI);

        List<Parameter> parameters = new ArrayList<>(context.inherited());
        parameters.addAll(parts.parameters);
        parameters.forEach(operation::addParametersItem);
        if (parts.body != null) {
            operation.setRequestBody(requestBody(parts.body, consumes, true));
        } else if (!parts.form.isEmpty()) {
            String[] formTypes = parts.multipart ? new String[]{MULTIPART_FORM_DATA}
                    : orDefault(filterForm(consumes), FORM_URLENCODED);
            operation.setRequestBody(requestBody(parts.form.schema(), formTypes, true));
        }

        Type returnType = resolveMember(implementation.getGenericReturnType(), type, implementation.getDeclaringClass());
        Type bodyType = unwrap(returnType, RESPONSE_WRAPPERS);
        boolean unknownEntity = isAnyOf(rawClass(bodyType), RESPONSE) || (isVoid(bodyType) && parts.suspended);
        String code = isVoid(bodyType) && !unknownEntity ? "204" : "200";
        operation.setResponses(responses(declaration, implementation, code,
                unknownEntity ? null : schemaFor(bodyType, openAPI), produces, openAPI));
        return operation;
    }

    private static final class OperationParts {
        final List<Parameter> parameters = new ArrayList<>();
        io.swagger.v3.oas.models.media.Schema<?> body;
        FormBuilder form;
        boolean multipart;
        boolean suspended;
    }

    private void collectParameters(Class<?> type, Method declaration, Method implementation, String[] consumes,
                                   OperationParts parts, OpenAPI openAPI) {
        parts.form = new FormBuilder(this);
        java.lang.reflect.Parameter[] parameters = declaration.getParameters();
        Type[] types = implementation.getGenericParameterTypes();
        for (int i = 0; i < parameters.length; i++) {
            java.lang.reflect.Parameter source = parameters[i];
            Type parameterType = resolveMember(types.length == parameters.length ? types[i] : source.getParameterizedType(),
                    type, implementation.getDeclaringClass());
            if (has(source, SUSPENDED)) {
                parts.suspended = true;
                continue;
            }
            if (isHidden(source) || isHidden(implementation.getParameters()[i])) {
                continue;
            }
            if (has(source, BEAN_PARAM)) {
                collectBeanParameters(rawClass(parameterType), parts, openAPI, new HashSet<>());
                continue;
            }
            if (!addParameter(source, parameterType, parts, openAPI) && !hasJaxRsAnnotation(source)) {
                parts.body = schemaFor(parameterType, openAPI);
            }
        }
    }

    /** Maps a JAX-RS parameter annotation; returns false when the element carries none. */
    private boolean addParameter(AnnotatedElement source, Type rawType, OperationParts parts, OpenAPI openAPI) {
        boolean optional = isWrapper(rawType, OPTIONAL);
        Type type = optional ? unwrap(rawType, Set.of(OPTIONAL)) : rawType;
        boolean hasDefault = has(source, DEFAULT_VALUE);
        Annotation annotation;
        String in;
        if ((annotation = find(source, PATH_PARAM)) != null) {
            in = "path";
        } else if ((annotation = find(source, QUERY_PARAM)) != null) {
            in = "query";
        } else if ((annotation = find(source, HEADER_PARAM)) != null) {
            in = "header";
        } else if ((annotation = find(source, COOKIE_PARAM)) != null) {
            in = "cookie";
        } else if ((annotation = find(source, FORM_PARAM)) != null) {
            parts.form.add(string(annotation, "value"), schemaFor(type, openAPI), false);
            return true;
        } else if ((annotation = find(source, JERSEY_FORM_DATA_PARAM)) != null) {
            parts.multipart = true;
            parts.form.add(string(annotation, "value"), schemaFor(type, openAPI), !optional && !hasDefault);
            return true;
        } else {
            return false;
        }
        // JAX-RS never rejects a missing query/header/cookie value, so only path parameters are required.
        Parameter parameter = parameter(in, string(annotation, "value"), false, type, source, openAPI);
        if (parameter != null) {
            parts.parameters.add(parameter);
        }
        return true;
    }

    private void collectBeanParameters(Class<?> bean, OperationParts parts, OpenAPI openAPI, Set<Class<?>> visited) {
        if (bean == null || !visited.add(bean)) {
            return;
        }
        for (Class<?> c : hierarchy(bean)) {
            for (Field field : c.getDeclaredFields()) {
                if (field.isSynthetic() || isHidden(field)) {
                    continue;
                }
                if (has(field, BEAN_PARAM)) {
                    collectBeanParameters(field.getType(), parts, openAPI, visited);
                } else {
                    addParameter(field, field.getGenericType(), parts, openAPI);
                }
            }
        }
    }

    private static String[] filterForm(String[] consumes) {
        return java.util.Arrays.stream(consumes)
                .filter(c -> c.startsWith(FORM_URLENCODED) || c.startsWith(MULTIPART_FORM_DATA))
                .toArray(String[]::new);
    }

    private static boolean hasJaxRsAnnotation(java.lang.reflect.Parameter parameter) {
        for (Annotation annotation : parameter.getAnnotations()) {
            String name = annotation.annotationType().getName();
            for (String pkg : PACKAGES) {
                if (name.startsWith(pkg)) {
                    return true; // @Context, @MatrixParam, ...: not part of the request body
                }
            }
            if (name.startsWith("org.glassfish.jersey.") || name.startsWith("org.jboss.resteasy.")) {
                return true;
            }
        }
        return false;
    }

    private static boolean isResourceMethod(Method method) {
        return has(method, PATH) || !httpMethods(method).isEmpty();
    }

    /** HTTP methods from annotations meta-annotated with {@code @HttpMethod} (@GET, @POST, custom ones...). */
    private static List<String> httpMethods(Method method) {
        List<String> result = new ArrayList<>();
        for (Annotation annotation : method.getAnnotations()) {
            String verb = string(find(annotation.annotationType(), HTTP_METHOD), "value");
            if (verb != null) {
                result.add(verb.toUpperCase());
            }
        }
        return result;
    }

    private static boolean isApplication(Class<?> type) {
        return isAnyOf(type, APPLICATION) && !APPLICATION.contains(type.getName());
    }

    private static String[] names(String simpleName) {
        String[] result = new String[PACKAGES.length];
        for (int i = 0; i < PACKAGES.length; i++) {
            result[i] = PACKAGES[i] + simpleName;
        }
        return result;
    }
}
