package com.brasil57.api.security;

public record AdminOwner(String email) {
    public boolean matches(String candidate) {
        return candidate != null && email != null && email.equalsIgnoreCase(candidate);
    }
}
