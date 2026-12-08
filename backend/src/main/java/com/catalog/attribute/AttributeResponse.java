package com.catalog.attribute;

public record AttributeResponse(long id, String code, String name, AttributeType type, boolean multiValued,
                                Long dictionaryId, String dictionaryName) {
}
