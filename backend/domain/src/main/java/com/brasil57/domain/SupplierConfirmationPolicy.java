package com.brasil57.domain;

public final class SupplierConfirmationPolicy {
    private SupplierConfirmationPolicy() {}

    public static boolean canTransition(SupplierStatus current, SupplierStatus next) {
        if (current == null || next == null) {
            return false;
        }
        return (next == SupplierStatus.Pending && current != SupplierStatus.Pending)
                || (current == SupplierStatus.Pending && (next == SupplierStatus.Confirmed || next == SupplierStatus.Unavailable));
    }
}
