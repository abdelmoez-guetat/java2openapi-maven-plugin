package com.example.library;

import org.glassfish.grizzly.http.server.HttpServer;
import org.glassfish.jersey.grizzly2.httpserver.GrizzlyHttpServerFactory;
import org.glassfish.jersey.server.ResourceConfig;

import java.net.URI;

/** Runs the library API on Grizzly: mvn compile exec:java -Dexec.mainClass=com.example.library.Main */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) throws Exception {
        ResourceConfig config = ResourceConfig.forApplicationClass(LibraryApplication.class)
                .packages("com.example.library.api");
        HttpServer server = GrizzlyHttpServerFactory.createHttpServer(URI.create("http://localhost:8080/api/"), config);
        Runtime.getRuntime().addShutdownHook(new Thread(server::shutdownNow));
        System.out.println("Library API on http://localhost:8080/api/books - Ctrl+C to stop");
        Thread.currentThread().join();
    }
}
