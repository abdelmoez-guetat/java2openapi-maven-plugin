package com.example.library.model;

import jakarta.validation.constraints.NotBlank;

import java.time.LocalDate;
import java.util.List;

public class Book {

    @NotBlank
    private String isbn;
    @NotBlank
    private String title;
    private long authorId;
    private LocalDate published;
    private List<Genre> genres;

    public String getIsbn() { return isbn; }
    public void setIsbn(String isbn) { this.isbn = isbn; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public long getAuthorId() { return authorId; }
    public void setAuthorId(long authorId) { this.authorId = authorId; }
    public LocalDate getPublished() { return published; }
    public void setPublished(LocalDate published) { this.published = published; }
    public List<Genre> getGenres() { return genres; }
    public void setGenres(List<Genre> genres) { this.genres = genres; }
}
