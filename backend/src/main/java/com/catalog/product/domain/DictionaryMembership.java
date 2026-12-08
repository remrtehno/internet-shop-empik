package com.catalog.product.domain;

import java.util.Map;
import java.util.Optional;

/** Answers "which dictionary does this value belong to?" for values prefetched in one query. */
@FunctionalInterface
public interface DictionaryMembership {

    Optional<Long> dictionaryOf(long valueId);

    static DictionaryMembership of(Map<Long, Long> dictionaryIdByValueId) {
        return valueId -> Optional.ofNullable(dictionaryIdByValueId.get(valueId));
    }
}
