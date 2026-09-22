package com.example.shop.api;

import com.example.shop.model.Category;
import com.example.shop.model.NewProduct;
import com.example.shop.model.PageResponse;
import com.example.shop.model.Product;
import com.example.shop.service.CatalogService;
import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Optional;

@RestController
@RequestMapping("/api/products")
@Tag(name = "Products", description = "Product catalogue")
public class ProductController {

    private final CatalogService catalog;

    public ProductController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping
    @Operation(summary = "List products")
    public PageResponse<Product> list(@RequestParam(defaultValue = "0") int page,
                                      @RequestParam(required = false) Category category) {
        List<Product> items = catalog.findAll().stream()
                .filter(p -> category == null || p.category() == category)
                .toList();
        return new PageResponse<>(items, page, items.size());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Find a product")
    @ApiResponse(responseCode = "200", description = "The product")
    @ApiResponse(responseCode = "404", description = "No such product")
    public ResponseEntity<Product> get(@PathVariable long id) {
        return ResponseEntity.of(catalog.find(id));
    }

    @GetMapping("/search")
    public List<Product> search(@RequestHeader("X-Tenant") String tenant,
                                @Parameter(description = "Free-text query") @RequestParam Optional<String> q) {
        return catalog.findAll().stream()
                .filter(p -> q.map(s -> p.name().contains(s)).orElse(true))
                .toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Product create(@Valid @RequestBody NewProduct product) {
        return catalog.create(product);
    }

    @PutMapping("/{id:\\d+}")
    public Product update(@PathVariable("id") long id, @Valid @RequestBody NewProduct product) {
        return catalog.save(id, product);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        catalog.delete(id);
    }

    @PostMapping(path = "/{id}/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public void uploadImage(@PathVariable long id, @RequestPart("file") MultipartFile file) {
        // stored elsewhere in a real application
    }

    @Hidden
    @GetMapping("/internal/reindex")
    public String reindex() {
        return "ok";
    }
}
