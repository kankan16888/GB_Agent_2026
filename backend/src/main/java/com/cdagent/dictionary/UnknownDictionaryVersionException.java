package com.cdagent.dictionary;

public class UnknownDictionaryVersionException extends RuntimeException {

    public UnknownDictionaryVersionException(String version) {
        super("Unknown dictionary version: " + version);
    }
}
