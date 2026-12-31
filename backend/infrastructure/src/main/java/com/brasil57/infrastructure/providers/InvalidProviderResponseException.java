package com.brasil57.infrastructure.providers;

public class InvalidProviderResponseException extends RuntimeException {
    public InvalidProviderResponseException(String message) {
        super(message);
    }

    public InvalidProviderResponseException(String message, Throwable cause) {
        super(message, cause);
    }
}
