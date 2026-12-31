package com.brasil57.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SupplierConfirmationPolicyTest {
    @ParameterizedTest
    @CsvSource({
            "NotRequested, Pending, true",
            "NotRequested, Confirmed, false",
            "Pending, Confirmed, true",
            "Pending, Unavailable, true",
            "Pending, Pending, false",
            "Unavailable, Confirmed, false",
            "Unavailable, Pending, true",
            "Confirmed, Pending, true"
    })
    void onlyValidTransitionsAreAllowed(SupplierStatus current, SupplierStatus next, boolean expected) {
        assertEquals(expected, SupplierConfirmationPolicy.canTransition(current, next));
    }
}
