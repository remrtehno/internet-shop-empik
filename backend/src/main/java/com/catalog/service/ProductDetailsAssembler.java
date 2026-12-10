package com.catalog.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.catalog.model.AttributeType;
import com.catalog.model.EffectiveAttribute;
import com.catalog.model.EffectiveAttributes;
import com.catalog.model.DictionaryValueRef;
import com.catalog.repository.DictionaryValueRepository;
import com.catalog.dto.DictionaryValueResponse;
import com.catalog.model.AttributeValue;
import com.catalog.model.Completeness;
import com.catalog.model.ProductEntity;
import com.catalog.dto.ProductDetailsResponse;
import com.catalog.dto.ProductDetailsResponse.AttributeValuesResponse;
import org.springframework.stereotype.Component;

/** Builds the product details DTO: values, dictionary labels, category path and completeness. */
@Component
public class ProductDetailsAssembler {

    private final CategoryService categoryService;
    private final DictionaryValueRepository dictionaryValues;

    public ProductDetailsAssembler(CategoryService categoryService, DictionaryValueRepository dictionaryValues) {
        this.categoryService = categoryService;
        this.dictionaryValues = dictionaryValues;
    }

    public ProductDetailsResponse toDetails(ProductEntity product, EffectiveAttributes effective) {
        Map<Long, List<AttributeValue>> values = product.currentValues();
        List<Long> refIds = values.values().stream().flatMap(List::stream)
                .filter(AttributeValue.DictionaryRef.class::isInstance)
                .map(v -> ((AttributeValue.DictionaryRef) v).valueId())
                .toList();
        Map<Long, DictionaryValueRef> labels = dictionaryValues.findRefs(refIds);

        // Effective order (required first, then name); values of attributes outside the category last.
        Map<Long, List<AttributeValue>> ordered = new LinkedHashMap<>();
        for (EffectiveAttribute attribute : effective.all()) {
            if (values.containsKey(attribute.id())) {
                ordered.put(attribute.id(), values.get(attribute.id()));
            }
        }
        values.forEach(ordered::putIfAbsent);

        List<AttributeValuesResponse> attributes = new ArrayList<>();
        ordered.forEach((attributeId, list) -> {
            boolean dictionary = effective.get(attributeId)
                    .map(a -> a.definition().type() == AttributeType.DICTIONARY)
                    .orElse(list.stream().anyMatch(AttributeValue.DictionaryRef.class::isInstance));
            List<DictionaryValueResponse> dictionaryLabels = !dictionary ? null : list.stream()
                    .filter(AttributeValue.DictionaryRef.class::isInstance)
                    .map(v -> labels.get(((AttributeValue.DictionaryRef) v).valueId()))
                    .filter(Objects::nonNull)
                    .map(ref -> new DictionaryValueResponse(ref.id(), ref.value()))
                    .toList();
            attributes.add(new AttributeValuesResponse(attributeId,
                    list.stream().map(AttributeValue::toScalar).toList(), dictionaryLabels));
        });

        return new ProductDetailsResponse(product.getId(), product.getName(), product.getEan(),
                product.getCategoryId(), categoryService.path(product.getCategoryId()), product.getStatus(),
                product.getVersion(), product.getCreatedAt(), product.getUpdatedAt(),
                Completeness.of(effective, values), attributes);
    }
}
