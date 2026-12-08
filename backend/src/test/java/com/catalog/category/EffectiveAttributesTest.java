package com.catalog.category;

import java.util.List;

import com.catalog.attribute.AttributeDefinition;
import com.catalog.attribute.AttributeType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EffectiveAttributesTest {

    private static final AttributeDefinition COLOR = new AttributeDefinition(1, "color", "Color", AttributeType.TEXT, false, null);
    private static final AttributeDefinition WEIGHT = new AttributeDefinition(2, "weight", "Weight", AttributeType.NUMBER, false, null);
    private static final AttributeDefinition BRAND = new AttributeDefinition(3, "brand", "Brand", AttributeType.TEXT, false, null);

    @Test
    void attributeDefinedSeveralTimesAlongThePathIsResolvedOnceAndRequiredIfAnyDefinitionIsRequired() {
        EffectiveAttributes effective = EffectiveAttributes.resolve(5, List.of(
                new AttributeAssignment(5, COLOR, 0, false),
                new AttributeAssignment(5, COLOR, 2, true),
                new AttributeAssignment(5, WEIGHT, 1, false),
                new AttributeAssignment(5, WEIGHT, 3, false)));

        assertThat(effective.all()).hasSize(2);
        assertThat(effective.get(COLOR.id())).hasValueSatisfying(a -> {
            assertThat(a.required()).isTrue();
            assertThat(a.inherited()).isFalse();
        });
        assertThat(effective.get(WEIGHT.id())).hasValueSatisfying(a -> {
            assertThat(a.required()).isFalse();
            assertThat(a.inherited()).isTrue();
        });
        assertThat(effective.required()).extracting(EffectiveAttribute::id).containsExactly(COLOR.id());
    }

    @Test
    void orderingIsRequiredFirstThenByName() {
        EffectiveAttributes effective = EffectiveAttributes.resolve(5, List.of(
                new AttributeAssignment(5, WEIGHT, 0, false),
                new AttributeAssignment(5, BRAND, 0, false),
                new AttributeAssignment(5, COLOR, 1, true)));

        assertThat(effective.all()).extracting(EffectiveAttribute::id).containsExactly(COLOR.id(), BRAND.id(), WEIGHT.id());
    }

    @Test
    void categoryWithoutAssignmentsHasNoAttributes() {
        EffectiveAttributes effective = EffectiveAttributes.resolve(5, List.of());
        assertThat(effective.all()).isEmpty();
        assertThat(effective.required()).isEmpty();
    }

    @Test
    void rejectsAssignmentsOfOtherCategories() {
        assertThatThrownBy(() -> EffectiveAttributes.resolve(5, List.of(new AttributeAssignment(6, COLOR, 0, true))))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
