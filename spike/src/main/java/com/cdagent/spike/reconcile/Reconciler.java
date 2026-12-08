// spike/src/main/java/com/cdagent/spike/reconcile/Reconciler.java
package com.cdagent.spike.reconcile;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class Reconciler {

    public record Input(BigDecimal total, Map<String, BigDecimal> byGroup, List<String> rows) {}

    public record Difference(String key, BigDecimal platform, BigDecimal erp, BigDecimal diff) {}

    public record Report(BigDecimal l1Diff, List<Difference> l2Diffs, List<Difference> l3Diffs, boolean passed) {}

    public Report reconcile(Input platform, Input erp) {
        BigDecimal l1 = platform.total().subtract(erp.total()).setScale(2, RoundingMode.HALF_UP);

        Set<String> groups = new LinkedHashSet<>(platform.byGroup().keySet());
        groups.addAll(erp.byGroup().keySet());
        List<Difference> l2 = new ArrayList<>();
        for (String group : groups) {
            BigDecimal p = platform.byGroup().getOrDefault(group, BigDecimal.ZERO);
            BigDecimal e = erp.byGroup().getOrDefault(group, BigDecimal.ZERO);
            if (p.compareTo(e) != 0) {
                l2.add(new Difference(group, p, e, p.subtract(e)));
            }
        }

        List<Difference> l3 = new ArrayList<>();
        Set<String> pRows = new HashSet<>(platform.rows());
        Set<String> eRows = new HashSet<>(erp.rows());

        Map<String, String> pByKey = new LinkedHashMap<>();
        pRows.forEach(r -> pByKey.put(entityKey(r), r));
        Map<String, String> eByKey = new LinkedHashMap<>();
        eRows.forEach(r -> eByKey.put(entityKey(r), r));

        Set<String> keys = new LinkedHashSet<>(pByKey.keySet());
        keys.addAll(eByKey.keySet());
        for (String key : keys) {
            String p = pByKey.get(key);
            String e = eByKey.get(key);
            if (p == null || e == null || !p.equals(e)) {
                l3.add(new Difference(key, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
            }
        }

        boolean passed = l1.compareTo(BigDecimal.ZERO) == 0 && l2.isEmpty() && pRows.equals(eRows);
        return new Report(l1, l2, l3, passed);
    }

    private static String entityKey(String row) {
        int last = row.lastIndexOf('|');
        return last < 0 ? row : row.substring(0, last);
    }
}
