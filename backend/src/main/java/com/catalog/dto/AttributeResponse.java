package com.catalog.dto;

import com.catalog.model.AttributeType;

public record AttributeResponse(long id, String code, String name, AttributeType type, boolean multiValued,
                                Long dictionaryId, String dictionaryName) {
}
