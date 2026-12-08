package com.catalog.product.domain;

import java.math.BigDecimal;

import com.catalog.attribute.AttributeType;

/**
 * A typed attribute value. Heterogeneous request values are converted into these types by
 * {@link AttributeValueParser}; nothing downstream works with raw JSON objects.
 */
public sealed interface AttributeValue {

    AttributeType type();

    /** Blank text is the only non-populated value; {@code false} and {@code 0} are populated. */
    boolean isPopulated();

    /** JSON-friendly scalar: String, BigDecimal, Boolean or Long (dictionary value id). */
    Object toScalar();

    record Text(String value) implements AttributeValue {
        public AttributeType type() {
            return AttributeType.TEXT;
        }

        public boolean isPopulated() {
            return value != null && !value.isBlank();
        }

        public Object toScalar() {
            return value;
        }
    }

    record Number(BigDecimal value) implements AttributeValue {
        public Number {
            value = normalize(value);
        }

        public AttributeType type() {
            return AttributeType.NUMBER;
        }

        public boolean isPopulated() {
            return value != null;
        }

        public Object toScalar() {
            return value;
        }

        /** 1.50 and 1.5 are the same value; avoids scientific notation (1E+2) for integers. */
        static BigDecimal normalize(BigDecimal v) {
            if (v == null) {
                return null;
            }
            BigDecimal stripped = v.stripTrailingZeros();
            return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
        }
    }

    record Bool(boolean value) implements AttributeValue {
        public AttributeType type() {
            return AttributeType.BOOLEAN;
        }

        public boolean isPopulated() {
            return true;
        }

        public Object toScalar() {
            return value;
        }
    }

    record DictionaryRef(long valueId) implements AttributeValue {
        public AttributeType type() {
            return AttributeType.DICTIONARY;
        }

        public boolean isPopulated() {
            return true;
        }

        public Object toScalar() {
            return valueId;
        }
    }
}
