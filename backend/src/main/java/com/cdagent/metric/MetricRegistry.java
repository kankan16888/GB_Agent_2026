package com.cdagent.metric;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * 指标解析：按编码、名称或别名解析到唯一口径。
 * 未登记 -> 口径未定义；同名多版本或多定义 -> 要求显式选择版本。
 */
@Service
public class MetricRegistry {

    private final MetricRepository repository;

    public MetricRegistry(MetricRepository repository) {
        this.repository = repository;
    }

    public MetricDefinition resolve(UUID tenantId, String nameOrAlias) {
        return resolve(tenantId, nameOrAlias, null);
    }

    public MetricDefinition resolve(UUID tenantId, String nameOrAlias, String version) {
        if (nameOrAlias == null || nameOrAlias.isBlank()) {
            throw new MetricUndefinedException("");
        }
        String keyword = nameOrAlias.trim();
        List<MetricDefinition> candidates = version == null
            ? repository.findAll(tenantId)
            : repository.findByVersion(tenantId, version);

        List<MetricDefinition> matches = candidates.stream()
            .filter(metric -> matches(metric, keyword))
            .toList();
        if (matches.isEmpty()) {
            if (version == null) {
                throw new MetricUndefinedException(keyword);
            }
            throw new MetricUndefinedException(keyword, version);
        }
        if (matches.size() > 1) {
            throw new MetricAmbiguousException(keyword, matches.stream()
                .map(metric -> metric.code() + "@" + metric.version())
                .toList());
        }
        return matches.get(0);
    }

    private static boolean matches(MetricDefinition metric, String keyword) {
        return metric.code().equalsIgnoreCase(keyword)
            || metric.name().equalsIgnoreCase(keyword)
            || metric.aliases().stream()
                .anyMatch(alias -> alias.toLowerCase(Locale.ROOT).equals(keyword.toLowerCase(Locale.ROOT)));
    }
}
