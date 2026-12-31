package com.brasil57.infrastructure.providers;

public class ExternalProviderException extends RuntimeException {
    private final boolean timeout;

    public ExternalProviderException(String message, Throwable cause, boolean timeout) {
        super(message, cause);
        this.timeout = timeout;
    }

    public ExternalProviderException(String message) {
        super(message);
        this.timeout = false;
    }

    public boolean isTimeout() {
        return timeout;
    }
}
