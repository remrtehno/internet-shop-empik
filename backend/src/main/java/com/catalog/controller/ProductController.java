package com.catalog.controller;

import java.net.URI;

import com.catalog.model.PageParams;
import com.catalog.dto.PageResponse;
import com.catalog.model.ProductStatus;
import com.catalog.model.ProductFilter;
import com.catalog.model.ProductSort;
import com.catalog.service.ProductCommandService;
import com.catalog.service.ProductQueryService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.catalog.dto.ProductDetailsResponse;
import com.catalog.dto.ProductListItem;
import com.catalog.dto.ProductRequest;

@RestController
@RequestMapping("/api/products")
public class ProductController {

    static final int DEFAULT_PAGE_SIZE = 25;
    static final int MAX_PAGE_SIZE = 100;

    private final ProductQueryService queries;
    private final ProductCommandService commands;

    public ProductController(ProductQueryService queries, ProductCommandService commands) {
        this.queries = queries;
        this.commands = commands;
    }

    @GetMapping
    public PageResponse<ProductListItem> list(@RequestParam(required = false) String search,
                                              @RequestParam(required = false) Long categoryId,
                                              @RequestParam(required = false) ProductStatus status,
                                              @RequestParam(required = false) Long attributeId,
                                              @RequestParam(required = false) Long dictionaryValueId,
                                              @RequestParam(required = false) String sort,
                                              @RequestParam(required = false) Integer page,
                                              @RequestParam(required = false) Integer size) {
        ProductFilter filter = new ProductFilter(search, categoryId, status, attributeId, dictionaryValueId).validated();
        return queries.list(filter, ProductSort.parse(sort), PageParams.of(page, size, DEFAULT_PAGE_SIZE, MAX_PAGE_SIZE));
    }

    @GetMapping("/{id}")
    public ProductDetailsResponse get(@PathVariable long id) {
        return queries.get(id);
    }

    @PostMapping
    public ResponseEntity<ProductDetailsResponse> create(@RequestBody ProductRequest request) {
        ProductDetailsResponse created = commands.create(request);
        return ResponseEntity.created(URI.create("/api/products/" + created.id())).body(created);
    }

    @PutMapping("/{id}")
    public ProductDetailsResponse update(@PathVariable long id, @RequestBody ProductRequest request) {
        return commands.update(id, request);
    }
}
