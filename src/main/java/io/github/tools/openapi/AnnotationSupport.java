package io.github.tools.openapi;

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Reflection helpers that look annotations up by fully-qualified name.
 * <p>
 * The scanned project's classes (and the Spring / JAX-RS annotations they use) live in a class
 * loader the plugin does not control, so annotation types are never referenced as classes here.
 * Attribute values are read reflectively. Spring's {@code @AliasFor} is not applied to plain JDK
 * annotation proxies, so callers must try every alias of an attribute.
 */
final class AnnotationSupport {

    private AnnotationSupport() {
    }

    static Annotation find(AnnotatedElement element, String... names) {
        if (element == null) {
            return null;
        }
        for (Annotation annotation : element.getAnnotations()) {
            String typeName = annotation.annotationType().getName();
            for (String name : names) {
                if (typeName.equals(name)) {
                    return annotation;
                }
            }
        }
        return null;
    }

    static boolean has(AnnotatedElement element, String... names) {
        return find(element, names) != null;
    }

    /** Finds an annotation directly on the element or on its annotations (composed annotations). */
    static Annotation findMeta(AnnotatedElement element, String... names) {
        return findMeta(element, names, new HashSet<>(), 0);
    }

    private static Annotation findMeta(AnnotatedElement element, String[] names, Set<Class<?>> visited, int depth) {
        Annotation direct = find(element, names);
        if (direct != null || depth >= 4) {
            return direct;
        }
        for (Annotation annotation : element.getAnnotations()) {
            Class<? extends Annotation> type = annotation.annotationType();
            if (type.getName().startsWith("java.lang.annotation.") || !visited.add(type)) {
                continue;
            }
            Annotation meta = findMeta(type, names, visited, depth + 1);
            if (meta != null) {
                return meta;
            }
        }
        return null;
    }

    /** Looks on the class, then its superclasses, then every implemented interface. */
    static Annotation findInHierarchy(Class<?> type, String... names) {
        for (Class<?> candidate : hierarchy(type)) {
            Annotation annotation = find(candidate, names);
            if (annotation != null) {
                return annotation;
            }
        }
        return null;
    }

    static Object attribute(Annotation annotation, String name) {
        if (annotation == null) {
            return null;
        }
        try {
            Method accessor = annotation.annotationType().getMethod(name);
            return accessor.invoke(annotation);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** First non-empty String value among the given attributes (aliases). */
    static String string(Annotation annotation, String... attributes) {
        for (String attribute : attributes) {
            Object value = attribute(annotation, attribute);
            if (value instanceof String s && !s.isEmpty()) {
                return s;
            }
            if (value instanceof String[] array && array.length > 0 && !array[0].isEmpty()) {
                return array[0];
            }
        }
        return null;
    }

    /** First non-empty String[] value among the given attributes (aliases). */
    static String[] strings(Annotation annotation, String... attributes) {
        for (String attribute : attributes) {
            Object value = attribute(annotation, attribute);
            if (value instanceof String[] array && array.length > 0) {
                return array;
            }
            if (value instanceof String s && !s.isEmpty()) {
                return new String[]{s};
            }
        }
        return new String[0];
    }

    static boolean bool(Annotation annotation, String attribute, boolean defaultValue) {
        Object value = attribute(annotation, attribute);
        return value instanceof Boolean b ? b : defaultValue;
    }

    static Class<?> type(Annotation annotation, String attribute) {
        Object value = attribute(annotation, attribute);
        return value instanceof Class<?> c ? c : null;
    }

    static Annotation nested(Annotation annotation, String attribute) {
        Object value = attribute(annotation, attribute);
        return value instanceof Annotation a ? a : null;
    }

    static Annotation[] nestedArray(Annotation annotation, String attribute) {
        Object value = attribute(annotation, attribute);
        return value instanceof Annotation[] a ? a : new Annotation[0];
    }

    /** The class, its superclasses (excluding Object), then all interfaces, breadth first. */
    static List<Class<?>> hierarchy(Class<?> type) {
        Set<Class<?>> result = new LinkedHashSet<>();
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            result.add(c);
        }
        Deque<Class<?>> queue = new ArrayDeque<>(result);
        while (!queue.isEmpty()) {
            for (Class<?> iface : queue.poll().getInterfaces()) {
                if (result.add(iface)) {
                    queue.add(iface);
                }
            }
        }
        return new ArrayList<>(result);
    }

    static boolean isConcrete(Class<?> type) {
        return type != null && !type.isInterface() && !type.isAnnotation() && !type.isEnum()
                && !Modifier.isAbstract(type.getModifiers());
    }

    /**
     * Instance methods that can be endpoints: declared in the class or a superclass, plus interface
     * default methods. Bridge and synthetic methods are dropped; overridden methods appear once, in
     * their most specific declaration. Order is deterministic.
     */
    static List<Method> endpointCandidates(Class<?> type) {
        Map<String, Method> bySignature = new LinkedHashMap<>();
        for (Class<?> c : hierarchy(type)) {
            for (Method method : sorted(c.getDeclaredMethods())) {
                int modifiers = method.getModifiers();
                if (method.isBridge() || method.isSynthetic() || Modifier.isStatic(modifiers)
                        || Modifier.isPrivate(modifiers)) {
                    continue;
                }
                if (c.isInterface() && !method.isDefault()) {
                    continue;
                }
                bySignature.putIfAbsent(signature(method), method);
            }
        }
        return new ArrayList<>(bySignature.values());
    }

    /**
     * Returns the declaration of {@code method} (itself, an overridden superclass method or an
     * interface method) that satisfies {@code annotated}, or null. This is how mapping annotations
     * placed on an API interface or a base class are inherited by the implementation.
     */
    static Method findAnnotatedDeclaration(Class<?> type, Method method, Predicate<Method> annotated) {
        if (annotated.test(method)) {
            return method;
        }
        for (Class<?> candidate : hierarchy(type)) {
            try {
                Method declared = candidate.getDeclaredMethod(method.getName(), method.getParameterTypes());
                if (annotated.test(declared)) {
                    return declared;
                }
            } catch (NoSuchMethodException ignored) {
                // not declared at this level
            }
        }
        return null;
    }

    private static Method[] sorted(Method[] methods) {
        Method[] copy = methods.clone();
        Arrays.sort(copy, Comparator.comparing(AnnotationSupport::signature));
        return copy;
    }

    private static String signature(Method method) {
        StringBuilder sb = new StringBuilder(method.getName()).append('(');
        for (Class<?> p : method.getParameterTypes()) {
            sb.append(p.getName()).append(',');
        }
        return sb.append(')').toString();
    }
}
