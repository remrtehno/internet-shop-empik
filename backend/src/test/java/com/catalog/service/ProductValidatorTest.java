package com.catalog.service;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.catalog.model.AttributeDefinition;
import com.catalog.model.AttributeType;
import com.catalog.model.AttributeAssignment;
import com.catalog.model.EffectiveAttributes;
import com.catalog.exception.FieldViolation;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static com.catalog.exception.ViolationCodes.ATTRIBUTE_NOT_APPLICABLE;
import static com.catalog.exception.ViolationCodes.INVALID_ATTRIBUTE_VALUE;
import static com.catalog.exception.ViolationCodes.INVALID_DICTIONARY_VALUE;
import static com.catalog.exception.ViolationCodes.REQUIRED_ATTRIBUTE_MISSING;
import static com.catalog.exception.ViolationCodes.TOO_MANY_VALUES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import com.catalog.model.AttributeValue;
import com.catalog.model.Completeness;
import com.catalog.model.DictionaryMembership;
import com.catalog.model.ProductState;
import com.catalog.model.ProductStatus;

class ProductValidatorTest {

    private static final long CATEGORY = 10;
    private static final long PUBLISHERS = 7;

    private static final AttributeDefinition AUTHOR = def(1, "Author", AttributeType.TEXT, true, null);
    private static final AttributeDefinition PAGES = def(2, "Pages", AttributeType.NUMBER, false, null);
    private static final AttributeDefinition HARDCOVER = def(3, "Hardcover", AttributeType.BOOLEAN, false, null);
    private static final AttributeDefinition PUBLISHER = def(4, "Publisher", AttributeType.DICTIONARY, false, PUBLISHERS);
    private static final AttributeDefinition SUBTITLE = def(5, "Subtitle", AttributeType.TEXT, false, null);

    /** Author, Pages, Hardcover and Publisher required; Subtitle optional. */
    private static final EffectiveAttributes BOOK = EffectiveAttributes.resolve(CATEGORY, List.of(
            new AttributeAssignment(CATEGORY, AUTHOR, 1, true),
            new AttributeAssignment(CATEGORY, PAGES, 0, true),
            new AttributeAssignment(CATEGORY, HARDCOVER, 0, true),
            new AttributeAssignment(CATEGORY, PUBLISHER, 2, true),
            new AttributeAssignment(CATEGORY, SUBTITLE, 0, false)));

    private static final DictionaryMembership MEMBERSHIP = DictionaryMembership.of(Map.of(101L, PUBLISHERS, 900L, 99L));

    private final ProductValidator validator = new ProductValidator();

    @Nested
    class ActiveInvariant {

        @Test
        void completeActiveProductIsValid() {
            assertThat(validate(ProductStatus.ACTIVE, complete())).isEmpty();
        }

        @Test
        void activeProductMissingRequiredAttributesIsRejected() {
            Map<Long, List<AttributeValue>> values = complete();
            values.remove(AUTHOR.id());
            values.remove(PUBLISHER.id());

            assertThat(validate(ProductStatus.ACTIVE, values))
                    .extracting(FieldViolation::code, FieldViolation::attributeId)
                    .containsExactlyInAnyOrder(
                            tuple(REQUIRED_ATTRIBUTE_MISSING, AUTHOR.id()),
                            tuple(REQUIRED_ATTRIBUTE_MISSING, PUBLISHER.id()));
        }

        @Test
        void draftProductMayBeIncomplete() {
            assertThat(validate(ProductStatus.DRAFT, Map.of())).isEmpty();
        }

        @Test
        void booleanFalseIsAPopulatedValue() {
            Map<Long, List<AttributeValue>> values = complete();
            values.put(HARDCOVER.id(), List.of(new AttributeValue.Bool(false)));
            assertThat(validate(ProductStatus.ACTIVE, values)).isEmpty();
        }

        @Test
        void numericZeroIsAPopulatedValue() {
            Map<Long, List<AttributeValue>> values = complete();
            values.put(PAGES.id(), List.of(new AttributeValue.Number(BigDecimal.ZERO)));
            assertThat(validate(ProductStatus.ACTIVE, values)).isEmpty();
        }

        @Test
        void blankTextIsNotAPopulatedValue() {
            Map<Long, List<AttributeValue>> values = complete();
            values.put(AUTHOR.id(), List.of(new AttributeValue.Text("   ")));
            assertThat(validate(ProductStatus.ACTIVE, values))
                    .extracting(FieldViolation::code)
                    .contains(REQUIRED_ATTRIBUTE_MISSING, INVALID_ATTRIBUTE_VALUE);
        }

        @Test
        void emptyMultivaluedCollectionIsNotPopulated() {
            Map<Long, List<AttributeValue>> values = complete();
            values.put(AUTHOR.id(), List.of());
            assertThat(validate(ProductStatus.ACTIVE, values))
                    .extracting(FieldViolation::code)
                    .containsExactly(REQUIRED_ATTRIBUTE_MISSING);
        }

        @Test
        void categoryWithoutRequiredAttributesAllowsActiveProducts() {
            EffectiveAttributes optionalOnly = EffectiveAttributes.resolve(CATEGORY,
                    List.of(new AttributeAssignment(CATEGORY, SUBTITLE, 0, false)));
            ProductState state = new ProductState(ProductStatus.ACTIVE, Map.of());

            assertThat(validator.validate(state, optionalOnly, MEMBERSHIP)).isEmpty();
            assertThat(Completeness.of(optionalOnly, Map.of())).isEqualTo(new Completeness(0, 0));
        }
    }

    @Nested
    class StatusIndependentRules {

        @Test
        void typeMismatchIsRejectedEvenForDrafts() {
            Map<Long, List<AttributeValue>> values = new LinkedHashMap<>();
            values.put(PAGES.id(), List.of(new AttributeValue.Text("many")));
            assertThat(validate(ProductStatus.DRAFT, values))
                    .extracting(FieldViolation::code).containsExactly(INVALID_ATTRIBUTE_VALUE);
        }

        @Test
        void singleValuedAttributeRejectsSeveralValues() {
            Map<Long, List<AttributeValue>> values = new LinkedHashMap<>();
            values.put(PAGES.id(), List.of(new AttributeValue.Number(BigDecimal.ONE), new AttributeValue.Number(BigDecimal.TEN)));
            assertThat(validate(ProductStatus.DRAFT, values))
                    .extracting(FieldViolation::code).containsExactly(TOO_MANY_VALUES);
        }

        @Test
        void multivaluedAttributeAcceptsSeveralValues() {
            Map<Long, List<AttributeValue>> values = new LinkedHashMap<>();
            values.put(AUTHOR.id(), List.of(new AttributeValue.Text("A"), new AttributeValue.Text("B")));
            assertThat(validate(ProductStatus.DRAFT, values)).isEmpty();
        }

        @Test
        void dictionaryValueMustBelongToTheAttributesDictionary() {
            Map<Long, List<AttributeValue>> values = new LinkedHashMap<>();
            values.put(PUBLISHER.id(), List.of(new AttributeValue.DictionaryRef(900)));
            assertThat(validate(ProductStatus.DRAFT, values))
                    .extracting(FieldViolation::code).containsExactly(INVALID_DICTIONARY_VALUE);

            values.put(PUBLISHER.id(), List.of(new AttributeValue.DictionaryRef(555)));
            assertThat(validate(ProductStatus.DRAFT, values))
                    .extracting(FieldViolation::code).containsExactly(INVALID_DICTIONARY_VALUE);
        }

        @Test
        void attributeOutsideTheCategoryIsRejected() {
            Map<Long, List<AttributeValue>> values = new LinkedHashMap<>();
            values.put(999L, List.of(new AttributeValue.Text("x")));
            assertThat(validate(ProductStatus.DRAFT, values))
                    .extracting(FieldViolation::code, FieldViolation::attributeId)
                    .containsExactly(tuple(ATTRIBUTE_NOT_APPLICABLE, 999L));
        }
    }

    @Nested
    class CompletenessCalculation {

        @Test
        void countsOnlyRequiredAttributesAndMultipleValuesOnce() {
            Map<Long, List<AttributeValue>> values = new LinkedHashMap<>();
            values.put(AUTHOR.id(), List.of(new AttributeValue.Text("A"), new AttributeValue.Text("B"), new AttributeValue.Text("C")));
            values.put(SUBTITLE.id(), List.of(new AttributeValue.Text("optional")));
            values.put(HARDCOVER.id(), List.of(new AttributeValue.Bool(false)));

            assertThat(Completeness.of(BOOK, values)).isEqualTo(new Completeness(2, 4));
        }

        @Test
        void completeProductIsFull() {
            assertThat(Completeness.of(BOOK, complete())).isEqualTo(new Completeness(4, 4));
        }
    }

    private List<FieldViolation> validate(ProductStatus status, Map<Long, List<AttributeValue>> values) {
        return validator.validate(new ProductState(status, values), BOOK, MEMBERSHIP);
    }

    private static Map<Long, List<AttributeValue>> complete() {
        Map<Long, List<AttributeValue>> values = new LinkedHashMap<>();
        values.put(AUTHOR.id(), List.of(new AttributeValue.Text("Arthur Conan Doyle")));
        values.put(PAGES.id(), List.of(new AttributeValue.Number(new BigDecimal("320"))));
        values.put(HARDCOVER.id(), List.of(new AttributeValue.Bool(true)));
        values.put(PUBLISHER.id(), List.of(new AttributeValue.DictionaryRef(101)));
        return values;
    }

    private static AttributeDefinition def(long id, String name, AttributeType type, boolean multi, Long dictionaryId) {
        return new AttributeDefinition(id, name.toLowerCase(), name, type, multi, dictionaryId);
    }
}
