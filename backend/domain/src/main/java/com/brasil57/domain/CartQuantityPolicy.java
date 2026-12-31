package com.brasil57.domain;

public final class CartQuantityPolicy {
    private CartQuantityPolicy() {}

    public static boolean canAdd(int current, int added, int available) {
        return current >= 0
                && added >= 1 && added <= 99
                && current + added <= 99
                && current + added <= available;
    }
}
