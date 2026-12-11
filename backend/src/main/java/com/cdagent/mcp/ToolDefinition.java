package com.cdagent.mcp;

import com.cdagent.toolgateway.ToolContext;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.Map;

/**
 * 只读工具声明，与 resources/mcp/tools.json 一一对应。
 * input_schema 使用 snake_case，与设计 6.2 的清单格式一致。
 */
public record ToolDefinition(
    String name,
    String description,
    @JsonProperty("input_schema") JsonNode inputSchema
) {

    /**
     * 工具执行体：只接收已通过 Schema 校验的参数；权限、范围与限额由工具网关执行。
     */
    @FunctionalInterface
    public interface ToolHandler {
        Object invoke(Map<String, Object> args, ToolContext context);
    }
}
