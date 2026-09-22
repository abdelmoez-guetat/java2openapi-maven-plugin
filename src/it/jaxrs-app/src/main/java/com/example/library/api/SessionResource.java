package com.example.library.api;

import com.example.library.model.Session;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.CookieParam;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

import java.util.UUID;

@Path("sessions")
@Produces(MediaType.APPLICATION_JSON)
public class SessionResource {

    @POST
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    public Session login(@FormParam("username") String username, @FormParam("password") String password) {
        return new Session(UUID.randomUUID().toString());
    }

    @DELETE
    @Deprecated
    public void logout(@CookieParam("SESSION") String session) {
    }
}
