package com.cdagent.erp.bos;

import com.cdagent.dictionary.UnknownFieldException;
import com.cdagent.mcp.ToolRegistry;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 把结构化的过滤器（字段 → 标量或数组）转换为 Bos Query 的 {@code params} Expression。
 *
 * <p>Bos 的 {@code params} 是嵌套二叉树：叶子 {@code {column, condition}}，
 * 组合节点 {@code {combine, expr1, expr2}}；不识别外层 {@code condition} 字符串。
 * 字段必须已在字典注册；过滤值只允许安全字符，避免把调用方输入拼成原生条件片段。</p>
 */
public final class BosQueryExpression {

    private static final int MAX_IDENTIFIER_LENGTH = 128;
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z0-9_]+(?:;[A-Za-z0-9_]+)*");
    private static final Pattern SAFE_VALUE = Pattern.compile("[A-Za-z0-9_.\\-~]+");
    private static final Pattern DATE_RANGE = Pattern.compile("\\d{8}~\\d{8}");

    private BosQueryExpression() {
    }

    /**
     * @param filters          字段 → 值（标量或数组）
     * @param table            表名，仅用于未知字段错误信息
     * @param registeredFields 大写字段名 → 字典中的真实字段名
     * @return Expression；无过滤条件时返回 {@code null}
     */
    public static Map<String, Object> build(Object filters, String table,
                                            Map<String, String> registeredFields) {
        if (filters == null) {
            return null;
        }
        if (!(filters instanceof Map<?, ?> map) || map.isEmpty()) {
            return null;
        }
        List<Map<String, Object>> clauses = new ArrayList<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            String field = String.valueOf(entry.getKey());
            requireIdentifier(field);
            String actual = resolveColumn(field, table, registeredFields);
            Object value = entry.getValue();
            if (value instanceof List<?> values) {
                if (values.isEmpty()) {
                    throw new ToolRegistry.InvalidToolArgumentsException(
                        "filter " + field + " must not be empty");
                }
                List<Map<String, Object>> leaves = new ArrayList<>();
                for (Object item : values) {
                    leaves.add(leaf(actual, safeValue(field, item)));
                }
                clauses.add(anyOf(leaves));
            } else {
                clauses.add(leaf(actual, safeValue(field, value)));
            }
        }
        return allOf(clauses);
    }

    /**
     * 叶子条件：普通值生成等值条件 {@code =value}；日期区间 {@code yyyyMMdd~yyyyMMdd}
     * 原样作为条件（真实 Bos 的范围语法）。
     */
    public static Map<String, Object> leaf(String column, String value) {
        Map<String, Object> expression = new LinkedHashMap<>();
        expression.put("column", column);
        expression.put("condition", value.contains("~") ? value : "=" + value);
        return expression;
    }

    /**
     * 以 and 连接左折叠；两个表达式可空，返回 {@code null} 表示无过滤。
     */
    public static Map<String, Object> and(Map<String, Object> left, Map<String, Object> right) {
        if (left == null) {
            return right;
        }
        if (right == null) {
            return left;
        }
        return combine("and", left, right);
    }

    public static Map<String, Object> allOf(List<Map<String, Object>> expressions) {
        return fold("and", expressions);
    }

    public static Map<String, Object> anyOf(List<Map<String, Object>> expressions) {
        return fold("or", expressions);
    }

    public static String safeValue(String field, Object value) {
        if (value instanceof Boolean flag) {
            return flag ? "true" : "false";
        }
        String text;
        if (value instanceof Number number) {
            text = new BigDecimal(number.toString()).toPlainString();
        } else if (value instanceof String string) {
            text = string.trim();
            if (text.isEmpty()) {
                throw new ToolRegistry.InvalidToolArgumentsException(
                    "filter " + field + " must not be blank");
            }
        } else {
            throw new ToolRegistry.InvalidToolArgumentsException(
                "filter " + field + " must be a string, number or boolean");
        }
        if (!SAFE_VALUE.matcher(text).matches()) {
            throw new ToolRegistry.InvalidToolArgumentsException(
                "filter " + field + " contains illegal characters");
        }
        if (text.contains("~") && !DATE_RANGE.matcher(text).matches()) {
            throw new ToolRegistry.InvalidToolArgumentsException(
                "filter " + field + " range must use yyyyMMdd~yyyyMMdd");
        }
        return text;
    }

    /**
     * 解析过滤列：普通字段必须登记；ColumnLink（如 {@code M_RETAIL_ID;C_STORE_ID}）
     * 只校验首段是本表已登记字段，后续段由 Bos 关联表解析。
     */
    private static String resolveColumn(String field, String table, Map<String, String> registeredFields) {
        int separator = field.indexOf(';');
        String head = separator >= 0 ? field.substring(0, separator) : field;
        String actual = registeredFields.get(head.toUpperCase(Locale.ROOT));
        if (actual == null) {
            throw new UnknownFieldException(table, field);
        }
        return separator >= 0 ? field : actual;
    }

    private static Map<String, Object> fold(String combine, List<Map<String, Object>> expressions) {
        if (expressions.isEmpty()) {
            return null;
        }
        Map<String, Object> result = expressions.get(0);
        for (int i = 1; i < expressions.size(); i++) {
            result = combine(combine, result, expressions.get(i));
        }
        return result;
    }

    private static Map<String, Object> combine(String combine, Map<String, Object> left,
                                               Map<String, Object> right) {
        Map<String, Object> expression = new LinkedHashMap<>();
        expression.put("combine", combine);
        expression.put("expr1", left);
        expression.put("expr2", right);
        return expression;
    }

    private static void requireIdentifier(String field) {
        if (field == null || field.isBlank() || field.length() > MAX_IDENTIFIER_LENGTH
            || !IDENTIFIER.matcher(field).matches()) {
            throw new ToolRegistry.InvalidToolArgumentsException("illegal field identifier: " + field);
        }
    }
}
