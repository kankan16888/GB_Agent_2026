package com.cdagent.mcp;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * MCP 只读工具清单：只暴露 name / description / input_schema，
 * 不返回内部实现、连接信息或任何凭据。需登录（由 SecurityConfig 统一要求）。
 */
@RestController
public class McpManifestController {

    private final ToolRegistry toolRegistry;

    public McpManifestController(ToolRegistry toolRegistry) {
        this.toolRegistry = toolRegistry;
    }

    @GetMapping("/api/mcp/tools")
    public Map<String, Object> tools() {
        return Map.of("tools", toolRegistry.list());
    }
}
