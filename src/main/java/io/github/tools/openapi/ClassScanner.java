package io.github.tools.openapi;

import org.apache.maven.plugin.logging.Log;

import java.io.File;
import java.io.IOException;
import java.net.JarURLConnection;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLConnection;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/** Lists the classes of the given packages (and sub-packages) from directories and JARs. */
public class ClassScanner {

    private final Log log;

    public ClassScanner(Log log) {
        this.log = log;
    }

    public Set<Class<?>> scanPackages(ClassLoader classLoader, String[] packages) {
        Set<Class<?>> classes = new LinkedHashSet<>();
        if (packages == null) {
            return classes;
        }

        for (String pkg : packages) {
            if (pkg == null || pkg.trim().isEmpty()) {
                continue;
            }
            String packageName = pkg.trim();
            String packagePath = packageName.replace('.', '/');

            try {
                Enumeration<URL> resources = classLoader.getResources(packagePath);
                while (resources.hasMoreElements()) {
                    URL resource = resources.nextElement();
                    String protocol = resource.getProtocol();

                    if ("file".equals(protocol)) {
                        File directory = toFile(resource);
                        if (directory.isDirectory()) {
                            scanDirectory(classLoader, directory, packageName, classes);
                        }
                    } else if ("jar".equals(protocol)) {
                        scanJar(classLoader, resource, packagePath, classes);
                    }
                }
            } catch (IOException e) {
                warn("Failed to scan package: " + packageName, e);
            }
        }

        return classes;
    }

    private static File toFile(URL resource) {
        try {
            return new File(resource.toURI());
        } catch (URISyntaxException | IllegalArgumentException e) {
            return new File(resource.getPath());
        }
    }

    private void scanDirectory(ClassLoader classLoader, File directory, String packageName, Set<Class<?>> classes) {
        File[] files = directory.listFiles();
        if (files == null) {
            return;
        }

        for (File file : files) {
            if (file.isDirectory()) {
                scanDirectory(classLoader, file, packageName + "." + file.getName(), classes);
            } else if (isClassFile(file.getName())) {
                String className = packageName + "." + file.getName().substring(0, file.getName().length() - 6);
                tryLoadClass(classLoader, className, classes);
            }
        }
    }

    private void scanJar(ClassLoader classLoader, URL resource, String packagePath, Set<Class<?>> classes) {
        try {
            URLConnection connection = resource.openConnection();
            if (!(connection instanceof JarURLConnection jarConnection)) {
                return;
            }
            // Without caching we own the JarFile and may close it without breaking the class loader.
            jarConnection.setUseCaches(false);
            try (JarFile jarFile = jarConnection.getJarFile()) {
                Enumeration<JarEntry> entries = jarFile.entries();
                while (entries.hasMoreElements()) {
                    JarEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (!entry.isDirectory() && name.startsWith(packagePath + "/") && isClassFile(name)) {
                        String className = name.substring(0, name.length() - 6).replace('/', '.');
                        tryLoadClass(classLoader, className, classes);
                    }
                }
            }
        } catch (IOException e) {
            warn("Failed to scan JAR resource: " + resource, e);
        }
    }

    private static boolean isClassFile(String name) {
        return name.endsWith(".class") && !name.endsWith("module-info.class") && !name.endsWith("package-info.class");
    }

    private void tryLoadClass(ClassLoader classLoader, String className, Set<Class<?>> classes) {
        try {
            classes.add(Class.forName(className, false, classLoader));
        } catch (ClassNotFoundException | LinkageError e) {
            if (log != null) {
                log.debug("Skipping class " + className + ": " + e);
            }
        }
    }

    private void warn(String message, Exception e) {
        if (log != null) {
            log.warn(message, e);
        }
    }
}
