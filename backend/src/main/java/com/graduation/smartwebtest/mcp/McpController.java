package com.graduation.smartwebtest.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.auth.AuthContext;
import com.graduation.smartwebtest.auth.AuthService;
import com.graduation.smartwebtest.dom.DomScanService;
import com.graduation.smartwebtest.execution.RunService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class McpController {
    private final ObjectMapper json;
    private final DomScanService dom;
    private final RunService runs;
    private final AuthService auth;

    public McpController(ObjectMapper json, DomScanService dom, RunService runs, AuthService auth) {
        this.json = json;
        this.dom = dom;
        this.runs = runs;
        this.auth = auth;
    }

    @GetMapping("/mcp")
    public ResponseEntity<Void> get() { return ResponseEntity.status(405).build(); }

    @PostMapping("/mcp")
    public ResponseEntity<?> post(@RequestBody JsonNode request,
        @RequestHeader(value = "Authorization", required = false) String authorization,
        @RequestHeader(value = "Origin", required = false) String origin,
        @RequestHeader(value = "Host", required = false) String host,
        @RequestHeader(value = "Accept", required = false) String accept,
        HttpServletRequest servletRequest) {
        String port = Integer.toString(servletRequest.getLocalPort());
        if (origin != null && !List.of("http://127.0.0.1:" + port, "http://localhost:" + port).contains(origin))
            throw new ApiException(HttpStatus.FORBIDDEN, "MCP_ORIGIN_REJECTED", "MCP 请求来源不允许");
        if (host == null || !List.of("127.0.0.1:" + port, "localhost:" + port).contains(host))
            throw new ApiException(HttpStatus.FORBIDDEN, "MCP_HOST_REJECTED", "MCP 请求主机不允许");
        AuthContext.Principal principal = authorization != null && authorization.startsWith("Bearer ")
            ? auth.fromMcpToken(authorization.substring(7)) : null;
        if (principal == null)
            throw new ApiException(HttpStatus.UNAUTHORIZED, "MCP_UNAUTHORIZED", "MCP 访问令牌无效");
        if (accept == null || !accept.contains("application/json") ||
            !accept.contains("text/event-stream"))
            return ResponseEntity.status(406).build();
        if (!request.isObject() || !"2.0".equals(request.path("jsonrpc").asText()))
            return ResponseEntity.badRequest().body(error(null, -32600, "Invalid Request"));
        String method = request.path("method").asText("");
        if (method.startsWith("notifications/"))
            return ResponseEntity.accepted().build();
        JsonNode id = request.get("id");
        if (id == null || id.isNull())
            return ResponseEntity.badRequest().body(error(null, -32600, "Missing request id"));
        AuthContext.set(principal);
        try {
            Object result = switch (method) {
                case "initialize" -> Map.of(
                    "protocolVersion", "2025-06-18",
                    "capabilities", Map.of("tools", Map.of("listChanged", false)),
                    "serverInfo", Map.of("name", "webtest-readonly", "version", "0.1.0"));
                case "ping" -> Map.of();
                case "tools/list" -> Map.of("tools", List.of(
                    tool("get_dom_snapshot", "读取已扫描的页面元素", "projectId"),
                    tool("analyze_run", "读取真实执行步骤与报告分析", "runId")));
                case "tools/call" -> call(request.path("params"));
                default -> null;
            };
            if (result == null) return ResponseEntity.ok(error(id, -32601, "Method not found"));
            return ResponseEntity.ok(Map.of("jsonrpc", "2.0", "id", id, "result", result));
        } catch (ApiException error) {
            return ResponseEntity.ok(error(id, -32602, error.getMessage()));
        } catch (RuntimeException error) {
            return ResponseEntity.ok(error(id, -32603, "Tool execution failed"));
        } finally {
            AuthContext.clear();
        }
    }

    private Object call(JsonNode params) {
        String name = params.path("name").asText();
        JsonNode args = params.path("arguments");
        if (args == null || !args.isObject()) return toolError("arguments 必须是对象");
        if (args.size() != 1) return toolError("只能提供一个 ID 参数");
        String field = switch (name) {
            case "get_dom_snapshot" -> "projectId";
            case "analyze_run" -> "runId";
            default -> null;
        };
        if (field == null) return toolError("未知工具");
        JsonNode value = args.get(field);
        if (value == null || !value.canConvertToLong() || value.asLong() < 1)
            return toolError(field + " 必须是正整数");
        Object data = name.equals("get_dom_snapshot") ? dom.getSnapshot(value.asLong())
            : runs.report(value.asLong());
        return Map.of("content", List.of(Map.of("type", "text", "text", stringify(data))),
            "structuredContent", Map.of("data", data), "isError", false);
    }

    private Map<String, Object> tool(String name, String description, String field) {
        return Map.of("name", name, "description", description,
            "inputSchema", Map.of("type", "object",
                "properties", Map.of(field, Map.of("type", "integer", "minimum", 1)),
                "required", List.of(field), "additionalProperties", false),
            "annotations", Map.of("readOnlyHint", true));
    }

    private Map<String, Object> toolError(String message) {
        return Map.of("content", List.of(Map.of("type", "text", "text", message)),
            "isError", true);
    }

    private String stringify(Object value) {
        try { return json.writeValueAsString(value); }
        catch (Exception error) { throw new IllegalStateException(error); }
    }

    private Map<String, Object> error(JsonNode id, int code, String message) {
        return Map.of("jsonrpc", "2.0", "id", id == null ? json.getNodeFactory().nullNode() : id,
            "error", Map.of("code", code, "message", message));
    }
}
