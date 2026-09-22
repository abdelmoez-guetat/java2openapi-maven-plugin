package io.github.tools.openapi;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.core.util.Json31;
import io.swagger.v3.core.util.Yaml;
import io.swagger.v3.core.util.Yaml31;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.SpecVersion;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Generates an OpenAPI document from the project's compiled Spring MVC controllers and JAX-RS
 * resources, without starting the application.
 */
@Mojo(
        name = "generate",
        defaultPhase = LifecyclePhase.PROCESS_CLASSES,
        requiresDependencyResolution = ResolutionScope.COMPILE_PLUS_RUNTIME,
        threadSafe = true
)
public class GenerateOpenApiMojo extends AbstractMojo {

    @Parameter(defaultValue = "${project.build.outputDirectory}", readonly = true)
    private File classesDirectory;

    @Parameter(defaultValue = "${project.build.directory}/generated-openapi", property = "openapi.outputDirectory")
    private File outputDirectory;

    /** File name; defaults to {@code openapi.json} or {@code openapi.yaml} depending on {@link #format}. */
    @Parameter(property = "openapi.outputFile")
    private String outputFile;

    /** {@code json} or {@code yaml}. An outputFile ending in .yaml/.yml always produces YAML. */
    @Parameter(defaultValue = "json", property = "openapi.format")
    private String format;

    /** Packages (and their sub-packages) holding the controllers / resources. Required. */
    @Parameter(property = "openapi.resourcePackages")
    private String[] resourcePackages;

    /** {@code 3.0.x} or {@code 3.1.x}. */
    @Parameter(defaultValue = "3.0.3", property = "openapi.version")
    private String openapiVersion;

    @Parameter(defaultValue = "Generated API", property = "openapi.title")
    private String title;

    @Parameter(property = "openapi.description")
    private String description;

    @Parameter(defaultValue = "1.0.0", property = "openapi.api.version")
    private String version;

    /** Server URLs written to the document's {@code servers} section. */
    @Parameter(property = "openapi.servers")
    private List<String> servers;

    @Parameter(defaultValue = "true", property = "openapi.scanSpring")
    private boolean scanSpring;

    @Parameter(defaultValue = "true", property = "openapi.scanJaxRs")
    private boolean scanJaxRs;

    @Parameter(defaultValue = "false", property = "openapi.skip")
    private boolean skip;

    @Parameter(defaultValue = "${project}", readonly = true)
    private MavenProject project;

    @Override
    public void execute() throws MojoExecutionException {
        if (skip) {
            getLog().info("Skipping OpenAPI generation (openapi.skip=true).");
            return;
        }
        if (resourcePackages == null || resourcePackages.length == 0) {
            getLog().warn("No resourcePackages configured for openapi generation.");
            return;
        }
        getLog().info("Generating OpenAPI specification...");

        boolean openapi31 = openapiVersion != null && openapiVersion.startsWith("3.1");
        try (URLClassLoader projectClassLoader = createProjectClassLoader()) {
            Set<Class<?>> classes = new ClassScanner(getLog()).scanPackages(projectClassLoader, resourcePackages);
            getLog().info("Found " + classes.size() + " classes across resourcePackages.");

            OpenAPI openAPI = newDocument(openapi31);

            if (scanSpring) {
                scan(new SpringMvcScanner(openapi31, getLog()), "Spring MVC controllers", classes, openAPI, projectClassLoader);
            }
            if (scanJaxRs) {
                scan(new JaxRsScanner(openapi31, getLog()), "JAX-RS resources", classes, openAPI, projectClassLoader);
            }

            OpenApiPostProcessor.process(openAPI);
            if (openAPI.getPaths().isEmpty()) {
                getLog().warn("No endpoints found in " + String.join(", ", resourcePackages) + ".");
            }

            Path written = write(openAPI, openapi31);
            getLog().info("OpenAPI specification (" + openAPI.getPaths().size() + " paths) successfully generated at: "
                    + written.toAbsolutePath());
        } catch (MojoExecutionException e) {
            throw e;
        } catch (Exception e) {
            throw new MojoExecutionException("Unable to generate OpenAPI specification", e);
        }
    }

    private void scan(OpenApiScanner scanner, String label, Set<Class<?>> classes, OpenAPI openAPI,
                      ClassLoader classLoader) {
        Set<Class<?>> supported = new LinkedHashSet<>();
        for (Class<?> type : classes) {
            try {
                if (scanner.supports(type)) {
                    supported.add(type);
                }
            } catch (LinkageError e) {
                getLog().debug("Skipping " + type.getName() + ": " + e);
            }
        }
        if (!supported.isEmpty()) {
            getLog().info("Scanning " + supported.size() + " " + label + "...");
            scanner.scan(supported, openAPI, classLoader);
        }
    }

    private OpenAPI newDocument(boolean openapi31) {
        OpenAPI openAPI = openapi31 ? new OpenAPI(SpecVersion.V31) : new OpenAPI();
        openAPI.setOpenapi(openapiVersion);
        Info info = new Info().title(title).version(version);
        if (description != null && !description.isBlank()) {
            info.setDescription(description);
        }
        openAPI.setInfo(info);
        if (servers != null) {
            for (String url : servers) {
                if (url != null && !url.isBlank()) {
                    openAPI.addServersItem(new Server().url(url.trim()));
                }
            }
        }
        openAPI.setComponents(new Components());
        openAPI.setPaths(new Paths());
        return openAPI;
    }

    private URLClassLoader createProjectClassLoader() throws Exception {
        Set<URL> urls = new LinkedHashSet<>();

        if (classesDirectory != null && classesDirectory.exists()) {
            urls.add(classesDirectory.toURI().toURL());
        }

        if (project != null) {
            List<String> classpathElements = new ArrayList<>();
            classpathElements.addAll(project.getCompileClasspathElements());
            classpathElements.addAll(project.getRuntimeClasspathElements());

            for (String element : classpathElements) {
                File file = new File(element);
                if (file.exists()) {
                    urls.add(file.toURI().toURL());
                }
            }
        }

        getLog().debug("Project ClassLoader URLs count: " + urls.size());
        return new URLClassLoader(urls.toArray(new URL[0]), Thread.currentThread().getContextClassLoader());
    }

    private Path write(OpenAPI openAPI, boolean openapi31) throws IOException {
        Files.createDirectories(outputDirectory.toPath());

        boolean yaml = "yaml".equalsIgnoreCase(format) || "yml".equalsIgnoreCase(format)
                || (outputFile != null && (outputFile.endsWith(".yaml") || outputFile.endsWith(".yml")));
        String fileName = outputFile != null && !outputFile.isBlank() ? outputFile : yaml ? "openapi.yaml" : "openapi.json";

        ObjectMapper mapper = yaml
                ? (openapi31 ? Yaml31.mapper() : Yaml.mapper())
                : (openapi31 ? Json31.mapper() : Json.mapper());
        String content = yaml
                ? mapper.writeValueAsString(openAPI)
                : mapper.writerWithDefaultPrettyPrinter().writeValueAsString(openAPI);

        Path outputPath = outputDirectory.toPath().resolve(fileName);
        Files.writeString(outputPath, content);
        return outputPath;
    }
}
