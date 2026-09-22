package com.example.library.api;

import com.example.library.model.Book;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.container.AsyncResponse;
import jakarta.ws.rs.container.Suspended;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;

@Path("books")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Tag(name = "Books", description = "Library catalogue")
public class BookResource {

    private static final Map<String, Book> BOOKS = new ConcurrentHashMap<>();

    @GET
    @Operation(summary = "List books")
    public List<Book> list(@QueryParam("author") Long authorId,
                           @QueryParam("limit") @DefaultValue("20") int limit) {
        return new ArrayList<>(BOOKS.values()).subList(0, Math.min(limit, BOOKS.size()));
    }

    @GET
    @Path("{isbn: [0-9-]+}")
    @Operation(summary = "Find a book by ISBN")
    public Book get(@PathParam("isbn") String isbn) {
        Book book = BOOKS.get(isbn);
        if (book == null) {
            throw new NotFoundException();
        }
        return book;
    }

    @POST
    @ApiResponse(responseCode = "201", description = "Book created",
            content = @Content(schema = @Schema(implementation = Book.class)))
    @ApiResponse(responseCode = "409", description = "ISBN already registered")
    public Response create(@Valid Book book, @Context UriInfo uriInfo) {
        BOOKS.put(book.getIsbn(), book);
        return Response.created(uriInfo.getAbsolutePathBuilder().path(book.getIsbn()).build()).entity(book).build();
    }

    @DELETE
    @Path("{isbn}")
    public void delete(@PathParam("isbn") String isbn) {
        BOOKS.remove(isbn);
    }

    @GET
    @Path("search")
    public List<Book> search(@BeanParam BookSearch search) {
        return List.of();
    }

    @GET
    @Path("{isbn}/cover")
    @Produces("image/png")
    public Response cover(@PathParam("isbn") String isbn) {
        return Response.noContent().build();
    }

    @GET
    @Path("count")
    @Produces(MediaType.TEXT_PLAIN)
    public CompletionStage<Integer> count() {
        return CompletableFuture.completedFuture(BOOKS.size());
    }

    @POST
    @Path("reindex")
    public void reindex(@Suspended AsyncResponse response) {
        response.resume(Response.accepted().build());
    }

    /** Sub-resource locator: no HTTP method, the returned resource handles /books/{isbn}/reviews. */
    @Path("{isbn}/reviews")
    public ReviewResource reviews(@PathParam("isbn") String isbn) {
        return new ReviewResource(isbn);
    }
}
