package com.catalog.product.service;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.catalog.dictionary.DictionaryValueRepository;
import com.catalog.product.domain.AttributeValue;
import com.catalog.product.domain.DictionaryMembership;
import com.catalog.product.domain.ProductState;
import org.springframework.stereotype.Component;

/** Prefetches the dictionary of every referenced dictionary value with one query. */
@Component
public class DictionaryMembershipLoader {

    private final DictionaryValueRepository dictionaryValues;

    public DictionaryMembershipLoader(DictionaryValueRepository dictionaryValues) {
        this.dictionaryValues = dictionaryValues;
    }

    public DictionaryMembership load(ProductState state) {
        return loadForValues(state.values().values().stream().flatMap(List::stream).toList());
    }

    public DictionaryMembership loadForValues(Collection<AttributeValue> values) {
        Set<Long> ids = new HashSet<>();
        for (AttributeValue value : values) {
            if (value instanceof AttributeValue.DictionaryRef ref) {
                ids.add(ref.valueId());
            }
        }
        Map<Long, Long> dictionaryByValue = new HashMap<>();
        dictionaryValues.findRefs(ids).forEach((id, ref) -> dictionaryByValue.put(id, ref.dictionaryId()));
        return DictionaryMembership.of(dictionaryByValue);
    }
}
