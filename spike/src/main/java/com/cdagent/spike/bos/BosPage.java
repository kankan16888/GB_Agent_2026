// spike/src/main/java/com/cdagent/spike/bos/BosPage.java
package com.cdagent.spike.bos;

import java.util.List;
import java.util.Map;

public record BosPage(List<Map<String, Object>> rows, int total) {}
