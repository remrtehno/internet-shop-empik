package com.catalog.product.domain;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class EanValidatorTest {

    @ParameterizedTest
    @ValueSource(strings = {"9780140439076", "96385074", "036000291452", "00012345600012", "4006381333931"})
    void acceptsValidGs1Codes(String ean) {
        assertThat(EanValidator.isValid(ean)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"9780140439077", "978014043907", "97801404390761", "12345", "97801404390a6", ""})
    void rejectsInvalidCodes(String ean) {
        assertThat(EanValidator.isValid(ean)).isFalse();
    }
}
