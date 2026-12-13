package com.cdagent.erp.bos;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BosEnvelopeTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void v08UsesTransactionArray() throws Exception {
        Map<String, Object> params = Map.of("table", "C_ORDER", "range", 1);

        Object envelope = BosEnvelope.v08("Query", params);
        assertInstanceOf(List.class, envelope);
        String json = mapper.writeValueAsString(envelope);

        assertTrue(json.startsWith("["));
        assertTrue(json.contains("\"command\":\"Query\""));
        assertTrue(json.contains("\"table\":\"C_ORDER\""));
        assertEquals(1, ((List<?>) envelope).size());
    }

    @Test
    void v2UsesTopLevelArray() throws Exception {
        Map<String, Object> params = Map.of("table", "C_ORDER", "range", 1);

        Object envelope = BosEnvelope.v2("Query", params);
        assertInstanceOf(List.class, envelope);
        String json = mapper.writeValueAsString(envelope);

        assertTrue(json.startsWith("["));
        assertTrue(json.contains("\"command\":\"Query\""));
        assertEquals(1, ((List<?>) envelope).size());
    }
}
