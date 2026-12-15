package com.graduation.smartwebtest.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.audit.AuditService;
import com.graduation.smartwebtest.project.ProjectResponse;
import com.graduation.smartwebtest.project.ProjectService;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** API 测试用例的校验与存储。 */
@Service
public class ApiCaseService {
    public static final List<String> METHODS = List.of("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS");
    public static final Set<String> ASSERTION_TYPES = Set.of(
        "STATUS_EQUALS", "STATUS_2XX", "BODY_CONTAINS", "JSON_PATH_EQUALS",
        "JSON_PATH_EXISTS", "HEADER_EQUALS", "RESPONSE_TIME_LT");
    private static final Set<String> RESTRICTED_HEADERS = Set.of(
        "host", "content-length", "connection", "transfer-encoding", "upgrade", "expect");

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final ProjectService projects;
    private final AuditService audit;

    public ApiCaseService(JdbcTemplate jdbc, ObjectMapper json, ProjectService projects, AuditService audit) {
        this.jdbc = jdbc;
        this.json = json;
        this.projects = projects;
        this.audit = audit;
    }

    public List<ApiCaseView> list(long projectId) {
        projects.get(projectId);
        return jdbc.query("SELECT * FROM api_case WHERE project_id=? ORDER BY updated_at DESC, id DESC",
            (rs, n) -> map(rs), projectId);
    }

    public ApiCaseView get(long caseId) {
        List<ApiCaseView> rows = jdbc.query("SELECT * FROM api_case WHERE id=?", (rs, n) -> map(rs), caseId);
        if (rows.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "API_CASE_NOT_FOUND", "接口用例不存在");
        projects.get(Long.parseLong(rows.get(0).projectId()));
        return rows.get(0);
    }

    @Transactional
    public ApiCaseView create(long projectId, ApiCaseRequest request) {
        ProjectResponse project = projects.get(projectId);
        if (!"ACTIVE".equals(project.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "PROJECT_ARCHIVED", "已归档项目不能创建接口用例");
        }
        ApiCaseRequest value = normalize(request);
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement(
                "INSERT INTO api_case(project_id,name,description,method,path,headers,query_params,body," +
                "assertions,variables,cleanup,status,created_at,updated_at) " +
                "VALUES (?,?,?,?,?,?,?,?,?,?,?,'ACTIVE',UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))",
                java.sql.Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, projectId);
            statement.setString(2, value.name());
            statement.setString(3, value.description());
            statement.setString(4, value.method());
            statement.setString(5, value.path());
            statement.setString(6, serialize(value.headers()));
            statement.setString(7, serialize(value.query()));
            statement.setString(8, value.body());
            statement.setString(9, serialize(value.assertions()));
            statement.setString(10, serialize(value.variables()));
            statement.setString(11, value.cleanup() == null ? null : serialize(value.cleanup()));
            return statement;
        }, keys);
        long id = keys.getKey().longValue();
        audit.record("API_CASE_CREATE", "API_CASE", id, "新建接口用例：" + value.name());
        return get(id);
    }

    @Transactional
    public ApiCaseView update(long caseId, ApiCaseRequest request) {
        ApiCaseView current = get(caseId);
        if ("ARCHIVED".equals(current.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "API_CASE_ARCHIVED", "已归档接口用例不能修改");
        }
        ApiCaseRequest value = normalize(request);
        jdbc.update("UPDATE api_case SET name=?,description=?,method=?,path=?,headers=?,query_params=?," +
                "body=?,assertions=?,variables=?,cleanup=?,updated_at=UTC_TIMESTAMP(3) WHERE id=? AND status='ACTIVE'",
            value.name(), value.description(), value.method(), value.path(), serialize(value.headers()),
            serialize(value.query()), value.body(), serialize(value.assertions()), serialize(value.variables()),
            value.cleanup() == null ? null : serialize(value.cleanup()), caseId);
        audit.record("API_CASE_UPDATE", "API_CASE", caseId, "更新接口用例：" + value.name());
        return get(caseId);
    }

    @Transactional
    public ApiCaseView archive(long caseId) {
        ApiCaseView current = get(caseId);
        jdbc.update("UPDATE api_case SET status='ARCHIVED', updated_at=UTC_TIMESTAMP(3) WHERE id=? AND status='ACTIVE'", caseId);
        audit.record("API_CASE_ARCHIVE", "API_CASE", caseId, "归档接口用例：" + current.name());
        return get(caseId);
    }

    private ApiCaseRequest normalize(ApiCaseRequest request) {
        if (request == null) throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "请求不能为空");
        String name = text(request.name(), 150, "用例名称");
        if (name == null) throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "用例名称不能为空");
        String method = request.method() == null ? "" : request.method().trim().toUpperCase(Locale.ROOT);
        if (!METHODS.contains(method)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "不支持的 HTTP 方法：" + method);
        }
        String path = request.path() == null ? "" : request.path().trim();
        if (path.isBlank() || path.length() > 1000 || !path.startsWith("/") || path.startsWith("//")
            || path.contains("://")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "接口路径必须以 / 开头且不能是绝对 URL");
        }
        if (path.contains("..")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "接口路径不能包含 ..");
        }
        Map<String, String> headers = normalizeMap(request.headers(), 30, 100, 2000, "请求头", true);
        Map<String, String> query = normalizeMap(request.query(), 30, 100, 1000, "查询参数", false);
        String body = request.body();
        if (body != null && body.length() > 200_000) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "请求体不能超过 200KB");
        }
        List<ApiAssertion> assertions = normalizeAssertions(request.assertions());
        List<ApiVariable> variables = normalizeVariables(request.variables());
        ApiCleanup cleanup = normalizeCleanup(request.cleanup());
        return new ApiCaseRequest(name, text(request.description(), 500, "描述"),
            method, path, headers, query, body == null || body.isBlank() ? null : body,
            assertions, variables, cleanup);
    }

    private ApiCleanup normalizeCleanup(ApiCleanup cleanup) {
        if (cleanup == null) return null;
        String method = cleanup.method() == null ? "" : cleanup.method().trim().toUpperCase(Locale.ROOT);
        if (!METHODS.contains(method)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "清理请求方法不合法：" + method);
        }
        String path = cleanup.path() == null ? "" : cleanup.path().trim();
        if (path.isBlank() || path.length() > 1000 || !path.startsWith("/") || path.startsWith("//")
            || path.contains("://") || path.contains("..")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "清理请求路径不合法");
        }
        String body = cleanup.body();
        if (body != null && body.length() > 200_000) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "清理请求体不能超过 200KB");
        }
        return new ApiCleanup(method, path,
            normalizeMap(cleanup.headers(), 30, 100, 2000, "清理请求头", true),
            normalizeMap(cleanup.query(), 30, 100, 1000, "清理查询参数", false),
            body == null || body.isBlank() ? null : body);
    }

    private Map<String, String> normalizeMap(Map<String, String> input, int maxSize, int maxKey, int maxValue,
                                             String label, boolean header) {
        if (input == null || input.isEmpty()) return Map.of();
        if (input.size() > maxSize) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", label + "最多 " + maxSize + " 项");
        }
        Map<String, String> values = new LinkedHashMap<>();
        for (var entry : input.entrySet()) {
            String key = entry.getKey() == null ? "" : entry.getKey().trim();
            String value = entry.getValue() == null ? "" : entry.getValue();
            if (key.isBlank() || key.length() > maxKey || value.length() > maxValue) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", label + "名称或值不合法");
            }
            if (header && (!key.matches("[A-Za-z0-9!#$%&'*+.^_`|~-]+") || RESTRICTED_HEADERS.contains(key.toLowerCase(Locale.ROOT)))) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "不允许的请求头：" + key);
            }
            values.put(key, value);
        }
        return Map.copyOf(values);
    }

    private List<ApiAssertion> normalizeAssertions(List<ApiAssertion> input) {
        if (input == null || input.isEmpty()) return List.of();
        if (input.size() > 20) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "断言最多 20 条");
        }
        List<ApiAssertion> assertions = new ArrayList<>();
        for (ApiAssertion assertion : input) {
            String type = assertion == null || assertion.type() == null ? ""
                : assertion.type().trim().toUpperCase(Locale.ROOT);
            if (!ASSERTION_TYPES.contains(type)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "不支持的断言类型：" + type);
            }
            String path = text(assertion.path(), 300, "断言路径");
            String expected = text(assertion.expected(), 2000, "断言期望值");
            if (type.startsWith("JSON_PATH_") && path == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", type + " 需要 JSON 路径");
            }
            if ((type.equals("STATUS_EQUALS") || type.equals("RESPONSE_TIME_LT")) && expected == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", type + " 需要数字期望值");
            }
            assertions.add(new ApiAssertion(type, path, expected));
        }
        return List.copyOf(assertions);
    }

    private List<ApiVariable> normalizeVariables(List<ApiVariable> input) {
        if (input == null || input.isEmpty()) return List.of();
        if (input.size() > 20) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "变量最多 20 个");
        }
        List<ApiVariable> variables = new ArrayList<>();
        Set<String> refs = new java.util.LinkedHashSet<>();
        for (ApiVariable variable : input) {
            String ref = variable == null || variable.ref() == null ? "" : variable.ref().trim();
            if (!ref.matches("API_VAR_[A-Z0-9_]{1,44}")) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "变量名必须形如 API_VAR_XXX");
            }
            if (!refs.add(ref)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "变量名重复：" + ref);
            }
            String value = variable.value() == null ? "" : variable.value();
            if (value.length() > 2000) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "变量值过长：" + ref);
            }
            variables.add(new ApiVariable(ref, value, Boolean.TRUE.equals(variable.sensitive())));
        }
        return List.copyOf(variables);
    }

    private ApiCaseView map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new ApiCaseView(
            Long.toString(rs.getLong("id")), Long.toString(rs.getLong("project_id")),
            rs.getString("name"), rs.getString("description"), rs.getString("method"), rs.getString("path"),
            readMap(rs.getString("headers")), readMap(rs.getString("query_params")), rs.getString("body"),
            readList(rs.getString("assertions"), new TypeReference<List<ApiAssertion>>() {}),
            readList(rs.getString("variables"), new TypeReference<List<ApiVariable>>() {}),
            readCleanup(rs.getString("cleanup")),
            rs.getString("status"),
            toInstant(rs.getObject("created_at", LocalDateTime.class)),
            toInstant(rs.getObject("updated_at", LocalDateTime.class)));
    }

    private Map<String, String> readMap(String text) {
        if (text == null || text.isBlank()) return Map.of();
        try { return json.readValue(text, new TypeReference<Map<String, String>>() {}); }
        catch (Exception error) { return Map.of(); }
    }

    private <T> List<T> readList(String text, TypeReference<List<T>> type) {
        if (text == null || text.isBlank()) return List.of();
        try { return json.readValue(text, type); } catch (Exception error) { return List.of(); }
    }

    private ApiCleanup readCleanup(String text) {
        if (text == null || text.isBlank()) return null;
        try { return json.readValue(text, ApiCleanup.class); } catch (Exception error) { return null; }
    }

    private String serialize(Object value) {
        try { return json.writeValueAsString(value); } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private static String text(String value, int max, String label) {
        if (value == null) return null;
        String text = value.trim();
        if (text.length() > max) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", label + "不能超过 " + max + " 字符");
        }
        return text.isBlank() ? null : text;
    }

    private static Instant toInstant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
