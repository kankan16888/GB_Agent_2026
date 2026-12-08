// spike/src/main/java/com/cdagent/spike/report/ReportHtmlRenderer.java
package com.cdagent.spike.report;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class ReportHtmlRenderer {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public String render(String title, List<Map<String, String>> rows, String artifactId, Instant now) {
        String json = toSafeJson(rows);
        StringBuilder body = new StringBuilder();
        for (Map<String, String> row : rows) {
            body.append("<tr><td data-drill=\"store:")
                .append(escape(row.get("store")))
                .append(":level:1\">").append(escape(row.get("store")))
                .append("</td><td>").append(escape(row.get("qty")))
                .append("</td><td>").append(escape(row.get("amount")))
                .append("</td></tr>");
        }
        return """
            <!doctype html>
            <html lang="zh-CN"><head><meta charset="utf-8">
            <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; img-src data:">
            <title>%s</title>
            <style>body{font-family:sans-serif;margin:24px}table{border-collapse:collapse}td,th{border:1px solid #ccc;padding:6px 10px}</style>
            </head><body>
            <h1>%s</h1><p>产物：%s，生成时间：%s</p>
            <table><thead><tr><th>门店</th><th>数量</th><th>金额</th></tr></thead><tbody>%s</tbody></table>
            <script>window.__REPORT__ = %s;</script>
            </body></html>
            """.formatted(escape(title), escape(title), escape(artifactId), now, body, json);
    }

    private static String toSafeJson(Object value) {
        try {
            return MAPPER.writeValueAsString(value).replace("</", "<\\/");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;").replace("<", "&lt;")
            .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
}
