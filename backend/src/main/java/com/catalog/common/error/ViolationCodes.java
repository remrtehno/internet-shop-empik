package com.catalog.common.error;

/** Machine-readable codes used inside {@link FieldViolation}s. */
public final class ViolationCodes {

    public static final String REQUIRED = "REQUIRED";
    public static final String INVALID_LENGTH = "INVALID_LENGTH";
    public static final String INVALID_EAN = "INVALID_EAN";
    public static final String REQUIRED_ATTRIBUTE_MISSING = "REQUIRED_ATTRIBUTE_MISSING";
    public static final String ATTRIBUTE_NOT_APPLICABLE = "ATTRIBUTE_NOT_APPLICABLE";
    public static final String INVALID_ATTRIBUTE_VALUE = "INVALID_ATTRIBUTE_VALUE";
    public static final String TOO_MANY_VALUES = "TOO_MANY_VALUES";
    public static final String INVALID_DICTIONARY_VALUE = "INVALID_DICTIONARY_VALUE";
    public static final String DUPLICATE_ATTRIBUTE = "DUPLICATE_ATTRIBUTE";
    public static final String UNKNOWN_CATEGORY = "UNKNOWN_CATEGORY";

    private ViolationCodes() {
    }
}
