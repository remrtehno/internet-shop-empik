package com.catalog.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.catalog.exception.ApiException;
import com.catalog.model.PageParams;
import com.catalog.dto.PageResponse;
import com.catalog.model.Completeness;
import com.catalog.model.ProductEntity;
import com.catalog.repository.ProductRepository;
import com.catalog.model.ProductFilter;
import com.catalog.repository.ProductListRepository;
import com.catalog.model.ProductSort;
import com.catalog.dto.ProductDetailsResponse;
import com.catalog.dto.ProductListItem;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ProductQueryService {

    private final ProductListRepository listRepository;
    private final ProductRepository products;
    private final CategoryService categories;
    private final ProductDetailsAssembler assembler;

    public ProductQueryService(ProductListRepository listRepository, ProductRepository products,
                               CategoryService categories, ProductDetailsAssembler assembler) {
        this.listRepository = listRepository;
        this.products = products;
        this.categories = categories;
        this.assembler = assembler;
    }

    public PageResponse<ProductListItem> list(ProductFilter filter, ProductSort sort, PageParams page) {
        List<ProductListRepository.Row> rows = listRepository.findPage(filter, sort, page);
        // A short first page already tells the total; otherwise count with the same WHERE clause.
        long total = page.page() == 0 && rows.size() < page.size() ? rows.size() : listRepository.count(filter);
        Map<Long, Completeness> completeness = listRepository.completeness(
                rows.stream().map(ProductListRepository.Row::id).toList());
        Set<Long> categoryIds = rows.stream().map(ProductListRepository.Row::categoryId).collect(Collectors.toSet());
        Map<Long, String> paths = categories.paths(categoryIds);
        List<ProductListItem> items = rows.stream()
                .map(r -> new ProductListItem(r.id(), r.name(), r.ean(), r.categoryId(),
                        paths.getOrDefault(r.categoryId(), ""), r.status(),
                        completeness.getOrDefault(r.id(), new Completeness(0, 0)), r.updatedAt()))
                .toList();
        return PageResponse.of(items, page, total);
    }

    public ProductDetailsResponse get(long id) {
        ProductEntity product = products.findWithValuesById(id)
                .orElseThrow(() -> ApiException.notFound("PRODUCT_NOT_FOUND", "Product " + id + " does not exist"));
        return assembler.toDetails(product, categories.effectiveAttributes(product.getCategoryId()));
    }
}
