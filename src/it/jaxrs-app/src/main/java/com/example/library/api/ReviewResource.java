package com.example.library.api;

import com.example.library.model.Review;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.QueryParam;

import java.util.List;

/** Reached only through BookResource#reviews, so it has no class-level @Path. */
public class ReviewResource {

    private final String isbn;

    public ReviewResource(String isbn) {
        this.isbn = isbn;
    }

    @GET
    public List<Review> list(@QueryParam("minStars") Integer minStars) {
        return List.of();
    }

    @POST
    public Review add(Review review) {
        return review;
    }
}
