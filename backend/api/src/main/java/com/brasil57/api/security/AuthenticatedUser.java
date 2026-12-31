package com.brasil57.api.security;

import java.io.Serial;
import java.io.Serializable;
import java.security.Principal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

public record AuthenticatedUser(
        UUID userId,
        String email,
        String securityStamp,
        List<String> roles,
        boolean adminMfa,
        boolean adminSetup
) implements Principal, Serializable {
    @Serial
    private static final long serialVersionUID = 1L;

    public AuthenticatedUser {
        roles = roles == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(roles));
    }

    @Override
    public String getName() {
        return userId.toString();
    }

    public boolean hasRole(String role) {
        return roles != null && roles.contains(role);
    }
}
