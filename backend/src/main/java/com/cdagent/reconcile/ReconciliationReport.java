package com.cdagent.reconcile;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 三级对账报告：级别、基准来源、指标版本、通过/差异、差异明细与生成时间。
 * 差异只保留基准值、平台值与差额；原因说明留空，待人工按口径、过滤、时点、权限、数据延迟填写。
 */
public record ReconciliationReport(
    String baselineSource,
    String metricVersion,
    OffsetDateTime generatedAt,
    List<Level> levels
) {

    public ReconciliationReport {
        levels = List.copyOf(levels);
    }

    public boolean passed() {
        return levels.stream().allMatch(Level::pass);
    }

    public String toJson(ObjectMapper mapper) {
        try {
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(this);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("对账报告无法序列化为 JSON", e);
        }
    }

    public String toMarkdown() {
        StringBuilder markdown = new StringBuilder();
        markdown.append("# 三级对账报告\n\n");
        markdown.append("- 基准来源：").append(baselineSource).append('\n');
        markdown.append("- 指标版本：").append(metricVersion).append('\n');
        markdown.append("- 生成时间：").append(generatedAt).append('\n');
        markdown.append("- 结论：").append(passed() ? "PASS" : "FAIL").append("\n\n");
        for (Level level : levels) {
            markdown.append("## ").append(level.level()).append(' ')
                .append(level.pass() ? "PASS" : "FAIL")
                .append("（比较项 ").append(level.compared()).append("）\n\n");
            if (level.differences().isEmpty()) {
                markdown.append("无差异。\n\n");
                continue;
            }
            markdown.append("| 维度 | 指标 | 基准 | 平台 | 差额 | 说明 |\n");
            markdown.append("|---|---|---|---|---|---|\n");
            for (Difference difference : level.differences()) {
                markdown.append("| ").append(difference.key())
                    .append(" | ").append(difference.metric())
                    .append(" | ").append(format(difference.baseline()))
                    .append(" | ").append(format(difference.platform()))
                    .append(" | ").append(format(difference.delta()))
                    .append(" | ").append(difference.explanation() == null ? "" : difference.explanation())
                    .append(" |\n");
            }
            markdown.append('\n');
        }
        return markdown.toString();
    }

    private static String format(BigDecimal value) {
        return value == null ? "—" : value.toPlainString();
    }

    /**
     * 单级结果：compared 是比较项数量（L1 指标数、L2 组×指标数、L3 行×指标数）。
     */
    public record Level(String level, boolean pass, int compared, List<Difference> differences) {
        public Level {
            differences = List.copyOf(differences);
        }
    }

    /**
     * 单条差异：key 是可读定位（如 A02|C02|2026-12-04|R005），dimensions 提供结构化定位。
     * delta = platform - baseline；任一侧缺失时为 null，不把缺失当作 0。
     */
    public record Difference(
        String key,
        Map<String, String> dimensions,
        String metric,
        BigDecimal baseline,
        BigDecimal platform,
        BigDecimal delta,
        String explanation
    ) {
        public Difference {
            dimensions = Map.copyOf(dimensions);
        }
    }
}
