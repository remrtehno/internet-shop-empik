package com.catalog.attribute;

/** Immutable attribute metadata. {@code dictionaryId} is non-null exactly for DICTIONARY attributes. */
public record AttributeDefinition(long id, String code, String name, AttributeType type, boolean multiValued,
                                  Long dictionaryId) {
}
