package com.catalog.controller;

import java.util.List;

import com.catalog.model.AttributeType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.catalog.dto.CategoryResponse;
import com.catalog.model.EffectiveAttribute;
import com.catalog.service.CategoryService;

@RestController
@RequestMapping("/api/categories")
public class CategoryController {

    private final CategoryService categoryService;

    public CategoryController(CategoryService categoryService) {
        this.categoryService = categoryService;
    }

    @GetMapping
    public List<CategoryResponse> list() {
        return categoryService.findAll();
    }

    @GetMapping("/{id}/attributes")
    public List<EffectiveAttributeResponse> effectiveAttributes(@PathVariable long id) {
        return categoryService.effectiveAttributes(id).all().stream()
                .map(EffectiveAttributeResponse::from)
                .toList();
    }

    public record EffectiveAttributeResponse(long id, String code, String name, AttributeType type,
                                             boolean multiValued, Long dictionaryId, boolean required,
                                             boolean inherited) {
        static EffectiveAttributeResponse from(EffectiveAttribute a) {
            var d = a.definition();
            return new EffectiveAttributeResponse(d.id(), d.code(), d.name(), d.type(), d.multiValued(),
                    d.dictionaryId(), a.required(), a.inherited());
        }
    }
}
