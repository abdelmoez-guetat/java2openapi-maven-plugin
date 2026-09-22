package com.example.library.api;

import com.example.library.model.Genre;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.QueryParam;

/** Aggregated by @BeanParam: every annotated field becomes a parameter. */
public class BookSearch {

    @QueryParam("q")
    private String query;

    @QueryParam("genre")
    private Genre genre;

    @QueryParam("page")
    @DefaultValue("0")
    private int page;

    @HeaderParam("Accept-Language")
    private String language;

    public String getQuery() { return query; }
    public Genre getGenre() { return genre; }
    public int getPage() { return page; }
    public String getLanguage() { return language; }
}
