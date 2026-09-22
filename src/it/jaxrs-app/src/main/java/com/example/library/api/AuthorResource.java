package com.example.library.api;

import com.example.library.model.Author;

import java.util.List;

public class AuthorResource implements AuthorApi {

    @Override
    public List<Author> list() {
        return List.of(new Author(1, "Ursula K. Le Guin"));
    }

    @Override
    public Author get(long id) {
        return new Author(id, "Ursula K. Le Guin");
    }
}
