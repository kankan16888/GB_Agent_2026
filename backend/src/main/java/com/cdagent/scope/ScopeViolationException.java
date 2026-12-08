package com.cdagent.scope;

public class ScopeViolationException extends RuntimeException {

    public ScopeViolationException() {
        super("Requested scope exceeds granted scope");
    }
}
