package com.catalog.service;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

import com.catalog.model.AttributeDefinition;
import com.catalog.exception.FieldViolation;
import com.catalog.exception.ViolationCodes;
import com.catalog.model.AttributeValue;

/**
 * Converts untyped JSON scalars (as produced by Jackson: String, Integer/Long/BigInteger, BigDecimal/Double, Boolean)
 * into {@link AttributeValue}s according to the attribute type. Every value is type-checked explicitly; nothing is
 * cast blindly. Blank strings are dropped (they are "not populated"), duplicates are collapsed.
 */
public final class AttributeValueParser {

    public static final int MAX_TEXT_LENGTH = 4000;
    /** Matches NUMERIC(20, 6). */
    static final int MAX_INTEGER_DIGITS = 14;
    static final int MAX_SCALE = 6;

    private AttributeValueParser() {
    }

    public record Result(List<AttributeValue> values, List<FieldViolation> violations) {
        public boolean isValid() {
            return violations.isEmpty();
        }
    }

    public static Result parse(AttributeDefinition definition, List<?> raw, String field) {
        List<FieldViolation> violations = new ArrayList<>();
        LinkedHashSet<AttributeValue> values = new LinkedHashSet<>();
        if (raw == null) {
            return new Result(List.of(), violations);
        }
        for (Object element : raw) {
            if (element == null) {
                violations.add(violation(definition, field, "null is not a valid value for '" + definition.name() + "'"));
                continue;
            }
            switch (definition.type()) {
                case TEXT -> parseText(definition, element, field, values, violations);
                case NUMBER -> parseNumber(definition, element, field, values, violations);
                case BOOLEAN -> {
                    if (element instanceof Boolean b) {
                        values.add(new AttributeValue.Bool(b));
                    } else {
                        violations.add(violation(definition, field, "'" + definition.name() + "' expects true or false"));
                    }
                }
                case DICTIONARY -> parseDictionaryRef(definition, element, field, values, violations);
            }
        }
        return new Result(List.copyOf(values), violations);
    }

    private static void parseText(AttributeDefinition d, Object element, String field,
                                  LinkedHashSet<AttributeValue> values, List<FieldViolation> violations) {
        if (!(element instanceof String s)) {
            violations.add(violation(d, field, "'" + d.name() + "' expects text"));
            return;
        }
        String text = s.strip();
        if (text.isEmpty()) {
            return;
        }
        if (text.length() > MAX_TEXT_LENGTH) {
            violations.add(violation(d, field, "'" + d.name() + "' must be at most " + MAX_TEXT_LENGTH + " characters"));
            return;
        }
        values.add(new AttributeValue.Text(text));
    }

    private static void parseNumber(AttributeDefinition d, Object element, String field,
                                    LinkedHashSet<AttributeValue> values, List<FieldViolation> violations) {
        BigDecimal number = switch (element) {
            case Integer i -> BigDecimal.valueOf(i);
            case Long l -> BigDecimal.valueOf(l);
            case Short s -> BigDecimal.valueOf(s);
            case BigInteger bi -> new BigDecimal(bi);
            case BigDecimal bd -> bd;
            case Double dbl when Double.isFinite(dbl) -> BigDecimal.valueOf(dbl);
            case Float f when Float.isFinite(f) -> new BigDecimal(f.toString());
            default -> null;
        };
        if (number == null) {
            violations.add(violation(d, field, "'" + d.name() + "' expects a number"));
            return;
        }
        AttributeValue.Number value = new AttributeValue.Number(number);
        BigDecimal normalized = value.value();
        if (normalized.scale() > MAX_SCALE || normalized.precision() - normalized.scale() > MAX_INTEGER_DIGITS) {
            violations.add(violation(d, field, "'" + d.name() + "' supports at most " + MAX_INTEGER_DIGITS
                    + " integer digits and " + MAX_SCALE + " decimal places"));
            return;
        }
        values.add(value);
    }

    private static void parseDictionaryRef(AttributeDefinition d, Object element, String field,
                                           LinkedHashSet<AttributeValue> values, List<FieldViolation> violations) {
        Long id = switch (element) {
            case Integer i -> i.longValue();
            case Long l -> l;
            case BigInteger bi when bi.bitLength() < 64 -> bi.longValue();
            default -> null;
        };
        if (id == null || id <= 0) {
            violations.add(violation(d, field, "'" + d.name() + "' expects a dictionary value id"));
            return;
        }
        values.add(new AttributeValue.DictionaryRef(id));
    }

    private static FieldViolation violation(AttributeDefinition d, String field, String message) {
        return FieldViolation.forAttribute(field, d.id(), ViolationCodes.INVALID_ATTRIBUTE_VALUE, message);
    }
}
