package com.example.library.api;

import com.example.library.model.Author;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import java.util.List;

/** Annotations on the interface are inherited by the implementing resource (JAX-RS spec 3.6). */
@Path("authors")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Authors")
public interface AuthorApi {

    @GET
    List<Author> list();

    @GET
    @Path("{id}")
    Author get(@PathParam("id") long id);
}
