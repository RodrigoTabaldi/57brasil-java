package com.brasil57.api.security;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;

public final class SameOriginHelper {
    private SameOriginHelper() {}

    public static boolean isSameOrigin(HttpServletRequest request) {
        String origin = request.getHeader("Origin");
        if (origin == null || origin.isBlank()) {
            return false;
        }
        URI uri;
        try {
            uri = URI.create(origin);
        } catch (IllegalArgumentException ex) {
            return false;
        }
        if (!uri.isAbsolute() || uri.getHost() == null || uri.getScheme() == null) {
            return false;
        }
        String reqScheme = request.getScheme();
        String reqHost = request.getServerName();
        int reqPort = request.getServerPort();
        int originPort = uri.getPort();
        if (originPort == -1) {
            originPort = "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
        }
        if (reqPort <= 0) {
            reqPort = "https".equalsIgnoreCase(reqScheme) ? 443 : 80;
        }
        return uri.getHost().equalsIgnoreCase(reqHost)
                && uri.getScheme().equalsIgnoreCase(reqScheme)
                && originPort == reqPort;
    }
}
