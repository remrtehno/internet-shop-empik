package com.catalog.common.error;

/**
 * A single business validation problem. {@code attributeId} is set for problems that belong to a
 * dynamic product attribute so that clients can attach the message to the right form field.
 */
public record FieldViolation(String field, Long attributeId, String code, String message) {

    public static FieldViolation of(String field, String code, String message) {
        return new FieldViolation(field, null, code, message);
    }

    public static FieldViolation forAttribute(String field, long attributeId, String code, String message) {
        return new FieldViolation(field, attributeId, code, message);
    }
}
