package com.catalog.category;

import com.catalog.attribute.AttributeDefinition;

/**
 * An attribute as it applies to one category after inheritance has been resolved.
 *
 * @param inherited {@code true} when the attribute is not assigned directly to the category but only to an ancestor
 */
public record EffectiveAttribute(AttributeDefinition definition, boolean required, boolean inherited) {

    public long id() {
        return definition.id();
    }
}
