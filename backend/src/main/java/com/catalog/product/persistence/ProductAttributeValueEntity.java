package com.catalog.product.persistence;

import java.math.BigDecimal;

import com.catalog.product.domain.AttributeValue;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** One typed EAV row. Exactly one of the typed columns is set (also enforced by a CHECK constraint). */
@Entity
@Table(name = "product_attribute_value")
public class ProductAttributeValueEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private ProductEntity product;

    @Column(name = "attribute_id", nullable = false)
    private Long attributeId;

    @Column(name = "text_value", columnDefinition = "text")
    private String textValue;

    @Column(name = "number_value", precision = 20, scale = 6)
    private BigDecimal numberValue;

    @Column(name = "boolean_value")
    private Boolean booleanValue;

    @Column(name = "dictionary_value_id")
    private Long dictionaryValueId;

    protected ProductAttributeValueEntity() {
    }

    ProductAttributeValueEntity(ProductEntity product, long attributeId, AttributeValue value) {
        this.product = product;
        this.attributeId = attributeId;
        switch (value) {
            case AttributeValue.Text t -> this.textValue = t.value();
            case AttributeValue.Number n -> this.numberValue = n.value();
            case AttributeValue.Bool b -> this.booleanValue = b.value();
            case AttributeValue.DictionaryRef r -> this.dictionaryValueId = r.valueId();
        }
    }

    public long getAttributeId() {
        return attributeId;
    }

    public AttributeValue toValue() {
        if (textValue != null) {
            return new AttributeValue.Text(textValue);
        }
        if (numberValue != null) {
            return new AttributeValue.Number(numberValue);
        }
        if (booleanValue != null) {
            return new AttributeValue.Bool(booleanValue);
        }
        return new AttributeValue.DictionaryRef(dictionaryValueId);
    }
}
