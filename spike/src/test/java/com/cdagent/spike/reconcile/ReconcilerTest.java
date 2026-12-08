// spike/src/test/java/com/cdagent/spike/reconcile/ReconcilerTest.java
package com.cdagent.spike.reconcile;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ReconcilerTest {

    @Test
    void detectsL1L2L3Differences() {
        var platform = new Reconciler.Input(
            new BigDecimal("1000.00"),
            Map.of("S001", new BigDecimal("600.00"), "S002", new BigDecimal("400.00")),
            List.of("S001|SKU-A|2", "S002|SKU-B|3"));
        var erp = new Reconciler.Input(
            new BigDecimal("1000.00"),
            Map.of("S001", new BigDecimal("600.00"), "S002", new BigDecimal("390.00")),
            List.of("S001|SKU-A|2", "S002|SKU-B|4"));

        var report = new Reconciler().reconcile(platform, erp);

        assertFalse(report.passed());
        assertEquals(0, report.l1Diff().compareTo(BigDecimal.ZERO));
        assertEquals(1, report.l2Diffs().size());
        assertEquals("S002", report.l2Diffs().get(0).key());
        assertEquals(1, report.l3Diffs().size());
    }

    @Test
    void passesWhenAllThreeLevelsMatch() {
        var same = new Reconciler.Input(
            new BigDecimal("100.00"), Map.of("S001", new BigDecimal("100.00")),
            List.of("S001|SKU-A|1"));
        assertTrue(new Reconciler().reconcile(same, same).passed());
    }
}
