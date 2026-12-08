package com.cdagent.spike;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SmokeTest {
    @Test
    void java21IsAvailable() {
        assertEquals(21, Runtime.version().feature());
    }
}
