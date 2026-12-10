package com.catalog.service;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.List;

import com.catalog.model.AttributeDefinition;
import com.catalog.model.AttributeType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import com.catalog.model.AttributeValue;

class AttributeValueParserTest {

    private static final AttributeDefinition TEXT = new AttributeDefinition(1, "t", "Title", AttributeType.TEXT, true, null);
    private static final AttributeDefinition NUMBER = new AttributeDefinition(2, "n", "Pages", AttributeType.NUMBER, false, null);
    private static final AttributeDefinition BOOL = new AttributeDefinition(3, "b", "Hardcover", AttributeType.BOOLEAN, false, null);
    private static final AttributeDefinition DICT = new AttributeDefinition(4, "d", "Publisher", AttributeType.DICTIONARY, true, 9L);

    @Test
    void textIsTrimmedBlankIsDroppedAndDuplicatesCollapse() {
        var result = AttributeValueParser.parse(TEXT, List.of(" Doyle ", "   ", "Doyle", "Christie"), "attributes");
        assertThat(result.isValid()).isTrue();
        assertThat(result.values()).containsExactly(new AttributeValue.Text("Doyle"), new AttributeValue.Text("Christie"));
    }

    @Test
    void textRejectsNonStrings() {
        assertThat(AttributeValueParser.parse(TEXT, List.of(42), "attributes").isValid()).isFalse();
    }

    @Test
    void numberAcceptsJsonNumbersOnly() {
        var ok = AttributeValueParser.parse(NUMBER, List.of(0), "attributes");
        assertThat(ok.values()).containsExactly(new AttributeValue.Number(BigDecimal.ZERO));

        assertThat(AttributeValueParser.parse(NUMBER, List.of(new BigDecimal("12.50")), "a").values())
                .containsExactly(new AttributeValue.Number(new BigDecimal("12.5")));
        assertThat(AttributeValueParser.parse(NUMBER, List.of(1.25d), "a").values())
                .containsExactly(new AttributeValue.Number(new BigDecimal("1.25")));
        assertThat(AttributeValueParser.parse(NUMBER, List.of("12"), "a").isValid()).isFalse();
        assertThat(AttributeValueParser.parse(NUMBER, List.of(true), "a").isValid()).isFalse();
        assertThat(AttributeValueParser.parse(NUMBER, List.of(Double.NaN), "a").isValid()).isFalse();
    }

    @Test
    void numberOutsideNumericRangeIsRejected() {
        assertThat(AttributeValueParser.parse(NUMBER, List.of(new BigDecimal("0.1234567")), "a").isValid()).isFalse();
        assertThat(AttributeValueParser.parse(NUMBER, List.of(new BigDecimal("123456789012345")), "a").isValid()).isFalse();
        assertThat(AttributeValueParser.parse(NUMBER, List.of(new BigDecimal("12345678901234.123456")), "a").isValid()).isTrue();
    }

    @Test
    void booleanAcceptsOnlyJsonBooleans() {
        assertThat(AttributeValueParser.parse(BOOL, List.of(false), "a").values())
                .containsExactly(new AttributeValue.Bool(false));
        assertThat(AttributeValueParser.parse(BOOL, List.of("false"), "a").isValid()).isFalse();
        assertThat(AttributeValueParser.parse(BOOL, List.of(0), "a").isValid()).isFalse();
    }

    @Test
    void dictionaryAcceptsPositiveIntegerIds() {
        assertThat(AttributeValueParser.parse(DICT, List.of(5, 6L, BigInteger.valueOf(7)), "a").values())
                .containsExactly(new AttributeValue.DictionaryRef(5), new AttributeValue.DictionaryRef(6),
                        new AttributeValue.DictionaryRef(7));
        assertThat(AttributeValueParser.parse(DICT, List.of(1.5d), "a").isValid()).isFalse();
        assertThat(AttributeValueParser.parse(DICT, List.of("5"), "a").isValid()).isFalse();
        assertThat(AttributeValueParser.parse(DICT, List.of(-1), "a").isValid()).isFalse();
    }

    @Test
    void nullElementsAreRejectedAndNullListIsEmpty() {
        var result = AttributeValueParser.parse(TEXT, Arrays.asList("a", null), "attributes");
        assertThat(result.violations()).singleElement()
                .satisfies(v -> assertThat(v.attributeId()).isEqualTo(TEXT.id()));
        assertThat(AttributeValueParser.parse(TEXT, null, "a").values()).isEmpty();
    }
}
