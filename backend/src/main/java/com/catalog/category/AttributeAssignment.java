package com.catalog.category;

import com.catalog.attribute.AttributeDefinition;

/**
 * One {@code category_attribute} row found on the ancestor path of {@code categoryId}.
 *
 * @param depth 0 when assigned to the category itself, 1 for its parent, and so on
 */
public record AttributeAssignment(long categoryId, AttributeDefinition definition, int depth, boolean required) {
}
