package com.cdagent.dictionary;

public class UnknownFieldException extends RuntimeException {

    public UnknownFieldException(String tableCode, String fieldCode) {
        super("Unknown dictionary field: " + tableCode + "." + fieldCode);
    }
}
