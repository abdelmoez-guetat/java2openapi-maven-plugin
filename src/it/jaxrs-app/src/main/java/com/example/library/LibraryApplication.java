package com.example.library;

import jakarta.ws.rs.ApplicationPath;
import jakarta.ws.rs.core.Application;

/** Every resource is served under /api: the plugin must prefix the generated paths. */
@ApplicationPath("api")
public class LibraryApplication extends Application {
}
