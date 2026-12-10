package com.catalog.service;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.catalog.exception.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.catalog.dto.CategoryResponse;
import com.catalog.model.AttributeAssignment;
import com.catalog.model.EffectiveAttributes;
import com.catalog.repository.CategoryRepository;

@Service
@Transactional(readOnly = true)
public class CategoryService {

    private final CategoryRepository categories;

    public CategoryService(CategoryRepository categories) {
        this.categories = categories;
    }

    public List<CategoryResponse> findAll() {
        return categories.findAllWithPaths();
    }

    /** @throws ApiException 404 when the category does not exist */
    public EffectiveAttributes effectiveAttributes(long categoryId) {
        if (!categories.exists(categoryId)) {
            throw ApiException.notFound("CATEGORY_NOT_FOUND", "Category " + categoryId + " does not exist");
        }
        return effectiveAttributes(List.of(categoryId)).get(categoryId);
    }

    /** Resolves several categories with a single recursive query (used for bulk batches). */
    public Map<Long, EffectiveAttributes> effectiveAttributes(Collection<Long> categoryIds) {
        Map<Long, List<AttributeAssignment>> byCategory = categories.findAssignmentsAlongPath(categoryIds).stream()
                .collect(Collectors.groupingBy(AttributeAssignment::categoryId));
        Map<Long, EffectiveAttributes> result = new HashMap<>();
        for (Long id : categoryIds) {
            result.put(id, EffectiveAttributes.resolve(id, byCategory.getOrDefault(id, List.of())));
        }
        return result;
    }

    public boolean exists(long categoryId) {
        return categories.exists(categoryId);
    }

    public String path(long categoryId) {
        return categories.findPath(categoryId).orElse("");
    }

    public Map<Long, String> paths(Collection<Long> categoryIds) {
        return categories.findPaths(categoryIds);
    }
}
