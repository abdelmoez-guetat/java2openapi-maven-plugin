package io.github.tools.openapi.fixture;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

@Path("/api/v1/items")
@Tag(name = "Items JAX-RS API")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class TestJaxRsResource {

    @GET
    @Path("/{itemId}")
    @Operation(summary = "Get item by ID", responses = {
            @ApiResponse(responseCode = "200", description = "Item found")
    })
    public UserDto getItem(@PathParam("itemId") Long itemId, @QueryParam("filter") String filter) {
        return new UserDto(itemId, "ItemName", "item@example.com");
    }

    @POST
    @Operation(summary = "Create item")
    public UserDto createItem(UserDto dto) {
        return dto;
    }
}
