package com.graduation.smartwebtest.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.auth.AuthContext;
import com.graduation.smartwebtest.auth.AuthService;
import com.graduation.smartwebtest.casework.CaseRequest;
import com.graduation.smartwebtest.casework.CaseService;
import com.graduation.smartwebtest.dom.DomScanService;
import com.graduation.smartwebtest.execution.RunService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Validator;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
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
    private final CaseService cases;
    private final Validator validator;
    private final JsonNode stepSchema;

    public McpController(ObjectMapper json, DomScanService dom, RunService runs, AuthService auth,
                         CaseService cases, Validator validator) throws IOException {
        this.json = json;
        this.dom = dom;
        this.runs = runs;
        this.auth = auth;
        this.cases = cases;
        this.validator = validator;
        try (var stream = new ClassPathResource("schema/generated-cases.schema.json").getInputStream()) {
            stepSchema = json.readTree(stream).at("/properties/cases/items/properties/steps");
        }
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
                    "serverInfo", Map.of("name", "webtest", "version", "0.2.0"));
                case "ping" -> Map.of();
                case "tools/list" -> Map.of("tools", List.of(
                    tool("list_dom_snapshots", "列出指定项目保存的页面", "projectId"),
                    tool("get_dom_snapshot", "读取指定页面的元素；省略 pagePath 时读取最近一次快照", "projectId"),
                    tool("analyze_run", "读取真实执行步骤与报告分析", "runId"),
                    importTool()));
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
        if (name.equals("import_case")) return importCase(args);
        String field = switch (name) {
            case "get_dom_snapshot", "list_dom_snapshots" -> "projectId";
            case "analyze_run" -> "runId";
            default -> null;
        };
        if (field == null) return toolError("未知工具");
        JsonNode value = args.get(field);
        if (!validId(value))
            return toolError(field + " 必须是正整数");
        JsonNode path = args.get("pagePath");
        if (args.size() != (path == null ? 1 : 2) || (path != null &&
            (!name.equals("get_dom_snapshot") || !path.isTextual() || path.asText().length() > 512)))
            return toolError("参数不合法");
        Object data = switch (name) {
            case "list_dom_snapshots" -> dom.listSnapshots(value.asLong());
            case "get_dom_snapshot" -> path == null ? dom.getSnapshot(value.asLong())
                : dom.getSnapshot(value.asLong(), path.asText());
            default -> runs.report(value.asLong());
        };
        return toolResult(data);
    }

    private Object importCase(JsonNode args) {
        JsonNode project = args.get("projectId");
        if (!validId(project) || args.size() != 2 || !args.path("testCase").isObject())
            return toolError("请提供 projectId 和 testCase");
        CaseRequest request;
        try { request = json.treeToValue(args.path("testCase"), CaseRequest.class); }
        catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            return toolError("testCase 结构不合法");
        }
        if (!validator.validate(request).isEmpty()) return toolError("用例标题、需求、路径或步骤不合法");
        return toolResult(cases.importFromAgent(project.asLong(), request).summary());
    }

    private static boolean validId(JsonNode value) {
        return value != null && value.isIntegralNumber() && value.canConvertToLong() && value.asLong() > 0;
    }

    private Object toolResult(Object data) {
        return Map.of("content", List.of(Map.of("type", "text", "text", stringify(data))),
            "structuredContent", Map.of("data", data), "isError", false);
    }

    private Map<String, Object> tool(String name, String description, String field) {
        Map<String, Object> properties = new java.util.LinkedHashMap<>();
        properties.put(field, Map.of("type", "integer", "minimum", 1));
        if (name.equals("get_dom_snapshot")) properties.put("pagePath", Map.of("type", "string", "maxLength", 512));
        return Map.of("name", name, "description", description,
            "inputSchema", Map.of("type", "object",
                "properties", properties,
                "required", List.of(field), "additionalProperties", false),
            "annotations", Map.of("readOnlyHint", true));
    }

    private Map<String, Object> importTool() {
        var draft = Map.of("type", "object", "additionalProperties", false,
            "required", List.of("title", "requirementText", "pagePath", "steps"),
            "properties", Map.of(
                "title", Map.of("type", "string", "minLength", 1, "maxLength", 150),
                "requirementText", Map.of("type", "string", "minLength", 1, "maxLength", 2000),
                "pagePath", Map.of("type", "string", "minLength", 1, "maxLength", 512),
                "steps", stepSchema));
        return Map.of("name", "import_case",
            "description", "把 Agent 编写的功能测试步骤导入为待审核草稿。请先读取 DOM 快照，引用其元素 ID。密码使用 TEST_SECRET_ 引用。由用户在工作台审核并运行。",
            "inputSchema", Map.of("type", "object", "additionalProperties", false,
                "required", List.of("projectId", "testCase"),
                "properties", Map.of("projectId", Map.of("type", "integer", "minimum", 1), "testCase", draft)),
            "annotations", Map.of("readOnlyHint", false, "destructiveHint", false, "idempotentHint", false));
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
