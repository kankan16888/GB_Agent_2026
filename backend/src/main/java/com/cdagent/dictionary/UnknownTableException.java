package com.cdagent.dictionary;

public class UnknownTableException extends RuntimeException {

    public UnknownTableException(String tableCode) {
        super("Unknown dictionary table: " + tableCode);
    }
}
