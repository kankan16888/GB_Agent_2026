package com.cdagent.scope;

public class ScopeTokenException extends RuntimeException {

    public ScopeTokenException(String message) {
        super(message);
    }

    public ScopeTokenException(String message, Throwable cause) {
        super(message, cause);
    }
}
