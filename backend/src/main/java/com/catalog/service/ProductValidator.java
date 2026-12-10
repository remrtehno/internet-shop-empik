package com.catalog.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import com.catalog.model.AttributeDefinition;
import com.catalog.model.EffectiveAttribute;
import com.catalog.model.EffectiveAttributes;
import com.catalog.exception.FieldViolation;
import com.catalog.exception.ViolationCodes;
import org.springframework.stereotype.Component;
import com.catalog.model.AttributeValue;
import com.catalog.model.DictionaryMembership;
import com.catalog.model.ProductState;
import com.catalog.model.ProductStatus;

/**
 * The single place where the complete resulting product state is validated before it is committed. Used by product
 * creation, manual updates (including category changes) and every bulk item.
 *
 * <ul>
 *   <li>Every attribute must apply to the product's category (including inherited attributes).</li>
 *   <li>Values must match the attribute type; single-valued attributes accept one value.</li>
 *   <li>Dictionary values must belong to the attribute's dictionary.</li>
 *   <li>ACTIVE products must have every effective required attribute populated (the core invariant).
 *       DRAFT products may be incomplete, but all other rules apply to them too.</li>
 * </ul>
 */
@Component
public class ProductValidator {

    static final String ATTRIBUTES_FIELD = "attributes";

    public List<FieldViolation> validate(ProductState state, EffectiveAttributes effective,
                                         DictionaryMembership membership) {
        List<FieldViolation> violations = new ArrayList<>();
        for (Map.Entry<Long, List<AttributeValue>> entry : state.values().entrySet()) {
            Optional<EffectiveAttribute> attribute = effective.get(entry.getKey());
            if (attribute.isEmpty()) {
                violations.add(FieldViolation.forAttribute(ATTRIBUTES_FIELD, entry.getKey(),
                        ViolationCodes.ATTRIBUTE_NOT_APPLICABLE,
                        "Attribute " + entry.getKey() + " does not apply to the product's category"));
                continue;
            }
            violations.addAll(validateValues(attribute.get().definition(), entry.getValue(), membership));
        }
        if (state.status() == ProductStatus.ACTIVE) {
            for (EffectiveAttribute required : effective.required()) {
                if (!isPopulated(state.values().get(required.id()))) {
                    violations.add(FieldViolation.forAttribute(ATTRIBUTES_FIELD, required.id(),
                            ViolationCodes.REQUIRED_ATTRIBUTE_MISSING,
                            "'" + required.definition().name() + "' is required for ACTIVE products"));
                }
            }
        }
        return violations;
    }

    /** Type, cardinality and dictionary membership of one attribute's values (status independent). */
    public List<FieldViolation> validateValues(AttributeDefinition definition, List<AttributeValue> values,
                                               DictionaryMembership membership) {
        List<FieldViolation> violations = new ArrayList<>();
        if (!definition.multiValued() && values.size() > 1) {
            violations.add(FieldViolation.forAttribute(ATTRIBUTES_FIELD, definition.id(), ViolationCodes.TOO_MANY_VALUES,
                    "'" + definition.name() + "' accepts a single value"));
        }
        for (AttributeValue value : values) {
            if (value.type() != definition.type()) {
                violations.add(FieldViolation.forAttribute(ATTRIBUTES_FIELD, definition.id(),
                        ViolationCodes.INVALID_ATTRIBUTE_VALUE,
                        "'" + definition.name() + "' expects a " + definition.type() + " value"));
            } else if (!value.isPopulated()) {
                violations.add(FieldViolation.forAttribute(ATTRIBUTES_FIELD, definition.id(),
                        ViolationCodes.INVALID_ATTRIBUTE_VALUE, "'" + definition.name() + "' must not be blank"));
            } else if (value instanceof AttributeValue.DictionaryRef ref) {
                Optional<Long> dictionary = membership.dictionaryOf(ref.valueId());
                if (dictionary.isEmpty() || !Objects.equals(dictionary.get(), definition.dictionaryId())) {
                    violations.add(FieldViolation.forAttribute(ATTRIBUTES_FIELD, definition.id(),
                            ViolationCodes.INVALID_DICTIONARY_VALUE,
                            "Value " + ref.valueId() + " is not part of the dictionary of '" + definition.name() + "'"));
                }
            }
        }
        return violations;
    }

    /** Populated = at least one populated value. {@code false} and {@code 0} count; blank text and [] do not. */
    public static boolean isPopulated(List<AttributeValue> values) {
        return values != null && values.stream().anyMatch(AttributeValue::isPopulated);
    }
}
