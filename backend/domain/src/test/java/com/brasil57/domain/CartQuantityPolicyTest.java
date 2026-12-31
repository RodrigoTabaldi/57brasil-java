package com.brasil57.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CartQuantityPolicyTest {
    @ParameterizedTest
    @CsvSource({
            "0, 1, 1, true",
            "1, 1, 1, false",
            "98, 1, 100, true",
            "99, 1, 100, false",
            "0, 0, 10, false",
            "0, -1, 10, false"
    })
    void respectsStockAndCartLimit(int current, int added, int available, boolean expected) {
        assertEquals(expected, CartQuantityPolicy.canAdd(current, added, available));
    }
}
