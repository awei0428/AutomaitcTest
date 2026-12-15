package com.graduation.smartwebtest.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.graduation.smartwebtest.audit.AuditService;
import com.graduation.smartwebtest.casework.TestDataTemplates;
import com.graduation.smartwebtest.project.ProjectResponse;
import com.graduation.smartwebtest.project.ProjectService;
import com.graduation.smartwebtest.security.TargetUrlPolicy;
import jakarta.annotation.PreDestroy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;

/** API 用例执行：变量解析、HTTP 请求、JSON/状态/响应时间断言、运行报告。 */
@Service
public class ApiRunService {
    private static final Logger log = LoggerFactory.getLogger(ApiRunService.class);
    private static final int MAX_RESPONSE_BYTES = 500_000;
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final ApiCaseService cases;
    private final ProjectService projects;
    private final TargetUrlPolicy urlPolicy;
    private final AuditService audit;
    private final HttpClient http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(10), runnable -> {
            Thread thread = new Thread(runnable, "api-run-worker");
            thread.setDaemon(true);
            return thread;
        });

    public ApiRunService(JdbcTemplate jdbc, ObjectMapper json, ApiCaseService cases,
                         ProjectService projects, TargetUrlPolicy urlPolicy, AuditService audit) {
        this.jdbc = jdbc;
        this.json = json;
        this.cases = cases;
        this.projects = projects;
        this.urlPolicy = urlPolicy;
        this.audit = audit;
    }

    public ApiRunView start(long caseId) {
        ApiCaseView testCase = cases.get(caseId);
        if (!"ACTIVE".equals(testCase.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "API_CASE_ARCHIVED", "已归档接口用例不能执行");
        }
        ProjectResponse project = projects.get(Long.parseLong(testCase.projectId()));
        if (!"ACTIVE".equals(project.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "PROJECT_ARCHIVED", "已归档项目不能执行");
        }
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement(
                "INSERT INTO api_run(api_case_id,project_id,status,created_at) VALUES (?,?,'QUEUED',UTC_TIMESTAMP(3))",
                java.sql.Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, caseId);
            statement.setLong(2, Long.parseLong(testCase.projectId()));
            return statement;
        }, keys);
        long runId = keys.getKey().longValue();
        try {
            workers.execute(() -> execute(runId, testCase, project));
        } catch (RejectedExecutionException error) {
            finishFailed(runId, "接口执行队列已满");
        }
        audit.record("API_RUN_START", "API_RUN", runId, "启动接口用例：" + testCase.name());
        return get(runId);
    }

    public ApiRunView get(long runId) {
        List<ApiRunView> rows = jdbc.query("SELECT r.*, c.name AS case_name FROM api_run r " +
            "LEFT JOIN api_case c ON c.id = r.api_case_id WHERE r.id=?", (rs, n) -> new ApiRunView(
            Long.toString(rs.getLong("id")), Long.toString(rs.getLong("api_case_id")),
            Long.toString(rs.getLong("project_id")), rs.getString("case_name"), rs.getString("status"),
            (Integer) rs.getObject("http_status"), (Long) rs.getObject("duration_ms"),
            readMap(rs.getString("response_headers")), rs.getString("response_body"),
            readAssertions(rs.getString("assertion_results")), readCleanupResult(rs.getString("cleanup_result")),
            rs.getInt("passed_count"),
            rs.getInt("failed_count"), rs.getString("error"),
            toInstant(rs.getObject("created_at", LocalDateTime.class)),
            toInstant(rs.getObject("started_at", LocalDateTime.class)),
            toInstant(rs.getObject("finished_at", LocalDateTime.class))), runId);
        if (rows.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "API_RUN_NOT_FOUND", "接口执行不存在");
        projects.get(Long.parseLong(rows.get(0).projectId()));
        return rows.get(0);
    }

    public List<ApiRunView> list(long projectId) {
        projects.get(projectId);
        return jdbc.query("SELECT r.*, c.name AS case_name FROM api_run r " +
            "LEFT JOIN api_case c ON c.id = r.api_case_id WHERE r.project_id=? " +
            "ORDER BY r.created_at DESC, r.id DESC LIMIT 100",
            (rs, n) -> get(rs.getLong("id")), projectId);
    }

    private void execute(long runId, ApiCaseView testCase, ProjectResponse project) {
        jdbc.update("UPDATE api_run SET status='RUNNING', started_at=UTC_TIMESTAMP(3) WHERE id=?", runId);
        try {
            Map<String, String> variables = resolveVariables(testCase.variables());
            String path = apply(testCase.path(), variables);
            String url = buildUrl(project.baseUrl(), path, testCase.query(), variables);
            urlPolicy.validateRequestUrl(url, project.baseUrl());
            Map<String, String> headers = new LinkedHashMap<>();
            for (var entry : testCase.headers().entrySet()) {
                headers.put(entry.getKey(), apply(entry.getValue(), variables));
            }
            String body = testCase.body() == null ? null : apply(testCase.body(), variables);
            if ("GET".equals(testCase.method()) || "HEAD".equals(testCase.method())) body = null;
            if (body != null && !body.isBlank() && testCase.headers().keySet().stream()
                .noneMatch(name -> name.equalsIgnoreCase("content-type"))) {
                headers.put("Content-Type", "application/json");
            }
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(REQUEST_TIMEOUT)
                .method(testCase.method(), body == null || body.isBlank()
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
            headers.forEach(builder::header);
            long started = System.nanoTime();
            HttpResponse<String> response = http.send(builder.build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            String responseBody = response.body() == null ? "" : response.body();
            if (responseBody.length() > MAX_RESPONSE_BYTES) {
                responseBody = responseBody.substring(0, MAX_RESPONSE_BYTES) + "\n…(截断)";
            }
            Map<String, String> responseHeaders = new LinkedHashMap<>();
            response.headers().map().forEach((key, values) -> responseHeaders.put(key,
                String.join(", ", values)));
            List<ApiAssertionResult> results = evaluate(testCase.assertions(), response.statusCode(),
                durationMs, responseBody, responseHeaders);
            ApiCleanupResult cleanupResult = testCase.cleanup() == null ? null
                : executeCleanup(testCase.cleanup(), project, variables);
            boolean cleanupFailed = cleanupResult != null && cleanupResult.error() != null;
            int passed = (int) results.stream().filter(ApiAssertionResult::passed).count();
            int failed = results.size() - passed + (cleanupFailed ? 1 : 0);
            Map<String, Object> snapshot = new LinkedHashMap<>();
            snapshot.put("method", testCase.method());
            snapshot.put("url", url);
            snapshot.put("headers", headers);
            snapshot.put("body", body);
            jdbc.update("UPDATE api_run SET status=?, http_status=?, duration_ms=?, request_snapshot=?," +
                    "response_headers=?, response_body=?, assertion_results=?, cleanup_result=?, passed_count=?, failed_count=?," +
                    "error=?, finished_at=UTC_TIMESTAMP(3) WHERE id=?",
                failed == 0 ? "PASSED" : "FAILED", response.statusCode(), durationMs,
                write(snapshot), write(responseHeaders), responseBody, write(results),
                cleanupResult == null ? null : write(cleanupResult), passed, failed, null, runId);
        } catch (Exception exception) {
            log.warn("API 执行失败 run={}", runId, exception);
            finishFailed(runId, exception.getMessage() == null ? exception.getClass().getSimpleName()
                : exception.getMessage());
        }
    }

    private Map<String, String> resolveVariables(List<ApiVariable> variables) {
        Map<String, String> values = new LinkedHashMap<>();
        for (ApiVariable variable : variables) {
            String value;
            try {
                value = TestDataTemplates.resolve(variable.value(), spec -> {
                    throw new IllegalArgumentException("接口用例内不支持 lastRun 模板：" + spec);
                });
            } catch (IllegalArgumentException error) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "API_VARIABLE_INVALID",
                    "变量 " + variable.ref() + " 解析失败：" + error.getMessage());
            }
            values.put(variable.ref(), value == null ? "" : value);
        }
        return values;
    }

    private String apply(String value, Map<String, String> variables) {
        if (value == null) return null;
        var matcher = java.util.regex.Pattern.compile(
            "\\{\\{\\s*(API_VAR_[A-Z0-9_]{1,44})\\s*\\}\\}").matcher(value);
        StringBuffer output = new StringBuffer();
        while (matcher.find()) {
            String ref = matcher.group(1);
            if (!variables.containsKey(ref)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "API_VARIABLE_MISSING", "未声明变量：" + ref);
            }
            matcher.appendReplacement(output,
                java.util.regex.Matcher.quoteReplacement(variables.get(ref)));
        }
        matcher.appendTail(output);
        try {
            return TestDataTemplates.resolve(output.toString(), spec -> {
                throw new IllegalArgumentException("接口用例内不支持 lastRun 模板：" + spec);
            });
        } catch (IllegalArgumentException error) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "API_TEMPLATE_INVALID", error.getMessage());
        }
    }

    private String buildUrl(String baseUrl, String path, Map<String, String> query,
                            Map<String, String> variables) {
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        String url = base + path;
        if (query != null && !query.isEmpty()) {
            StringBuilder suffix = new StringBuilder(url.contains("?") ? "&" : "?");
            boolean first = true;
            for (var entry : query.entrySet()) {
                if (!first) suffix.append('&');
                first = false;
                suffix.append(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8)).append('=')
                    .append(URLEncoder.encode(apply(entry.getValue(), variables), StandardCharsets.UTF_8));
            }
            url += suffix;
        }
        return url;
    }

    private List<ApiAssertionResult> evaluate(List<ApiAssertion> assertions, int status, long durationMs,
                                              String body, Map<String, String> headers) {
        List<ApiAssertion> effective = assertions == null || assertions.isEmpty()
            ? List.of(new ApiAssertion("STATUS_2XX", null, null)) : assertions;
        JsonNode root = null;
        if (effective.stream().anyMatch(item -> item.type().startsWith("JSON_PATH_"))) {
            try { root = json.readTree(body); }
            catch (Exception error) {
                throw new IllegalStateException("响应不是合法 JSON，无法执行 JSON 断言");
            }
        }
        List<ApiAssertionResult> results = new ArrayList<>();
        int index = 0;
        for (ApiAssertion assertion : effective) {
            index++;
            String actual = null;
            boolean passed;
            String message;
            switch (assertion.type()) {
                case "STATUS_EQUALS" -> {
                    actual = Integer.toString(status);
                    passed = actual.equals(assertion.expected());
                    message = passed ? "状态码匹配" : "期望 " + assertion.expected() + "，实际 " + status;
                }
                case "STATUS_2XX" -> {
                    actual = Integer.toString(status);
                    passed = status >= 200 && status < 300;
                    message = passed ? "状态码为 2xx" : "期望 2xx，实际 " + status;
                }
                case "BODY_CONTAINS" -> {
                    actual = body;
                    passed = body != null && body.contains(assertion.expected());
                    message = passed ? "响应包含期望文本" : "响应不包含：" + assertion.expected();
                }
                case "RESPONSE_TIME_LT" -> {
                    actual = Long.toString(durationMs);
                    long limit;
                    try { limit = Long.parseLong(assertion.expected()); }
                    catch (NumberFormatException error) { limit = -1; }
                    passed = limit > 0 && durationMs < limit;
                    message = passed ? "响应时间 " + durationMs + "ms < " + limit + "ms"
                        : "响应时间 " + durationMs + "ms 未小于 " + assertion.expected() + "ms";
                }
                case "HEADER_EQUALS" -> {
                    String expectedHeader = assertion.path() == null ? "" : assertion.path().toLowerCase(Locale.ROOT);
                    actual = headers.entrySet().stream().filter(item -> item.getKey().equalsIgnoreCase(expectedHeader))
                        .map(Map.Entry::getValue).findFirst().orElse(null);
                    passed = actual != null && actual.equals(assertion.expected());
                    message = passed ? "响应头匹配" : "响应头 " + assertion.path() + " 期望 "
                        + assertion.expected() + "，实际 " + actual;
                }
                case "JSON_PATH_EXISTS" -> {
                    JsonNode node = at(root, assertion.path());
                    actual = node == null ? null : node.toString();
                    passed = node != null && !node.isMissingNode() && !node.isNull();
                    message = passed ? "JSON 路径存在" : "JSON 路径不存在：" + assertion.path();
                }
                case "JSON_PATH_EQUALS" -> {
                    JsonNode node = at(root, assertion.path());
                    actual = node == null ? null : node.isTextual() ? node.asText() : node.toString();
                    passed = actual != null && actual.equals(assertion.expected());
                    message = passed ? "JSON 路径值匹配" : "JSON 路径 " + assertion.path() + " 期望 "
                        + assertion.expected() + "，实际 " + actual;
                }
                default -> { passed = false; message = "未知断言类型"; }
            }
            results.add(new ApiAssertionResult(index, assertion.type(), assertion.path(),
                assertion.expected(), actual, passed, message));
        }
        return results;
    }

    private JsonNode at(JsonNode root, String path) {
        if (root == null || path == null) return null;
        String text = path.trim();
        if (text.startsWith("$")) text = text.substring(1);
        if (text.startsWith(".")) text = text.substring(1);
        if (text.isBlank()) return root;
        JsonNode current = root;
        for (String part : text.split("\\.")) {
            if (current == null) return null;
            String name = part;
            Integer index = null;
            int bracket = part.indexOf('[');
            if (bracket >= 0 && part.endsWith("]")) {
                name = part.substring(0, bracket);
                try { index = Integer.parseInt(part.substring(bracket + 1, part.length() - 1)); }
                catch (NumberFormatException error) { return null; }
            }
            if (!name.isBlank()) current = current.get(name);
            if (index != null && current != null) current = current.get(index);
        }
        return current;
    }

    private ApiCleanupResult executeCleanup(ApiCleanup cleanup, ProjectResponse project,
                                            Map<String, String> variables) {
        try {
            String path = apply(cleanup.path(), variables);
            String url = buildUrl(project.baseUrl(), path, cleanup.query(), variables);
            urlPolicy.validateRequestUrl(url, project.baseUrl());
            String body = cleanup.body() == null ? null : apply(cleanup.body(), variables);
            if ("GET".equals(cleanup.method()) || "HEAD".equals(cleanup.method())) body = null;
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(REQUEST_TIMEOUT)
                .method(cleanup.method(), body == null || body.isBlank()
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
            boolean hasContentType = false;
            for (var entry : cleanup.headers().entrySet()) {
                if (entry.getKey().equalsIgnoreCase("content-type")) hasContentType = true;
                builder.header(entry.getKey(), apply(entry.getValue(), variables));
            }
            if (body != null && !body.isBlank() && !hasContentType) {
                builder.header("Content-Type", "application/json");
            }
            HttpResponse<String> response = http.send(builder.build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return new ApiCleanupResult(response.statusCode(),
                    "清理请求返回 HTTP " + response.statusCode());
            }
            return new ApiCleanupResult(response.statusCode(), null);
        } catch (Exception exception) {
            return new ApiCleanupResult(null, "清理请求失败："
                + (exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage()));
        }
    }

    private void finishFailed(long runId, String error) {
        jdbc.update("UPDATE api_run SET status='FAILED', error=?, finished_at=UTC_TIMESTAMP(3) WHERE id=?",
            truncate(error, 1000), runId);
    }

    private Map<String, String> readMap(String text) {
        if (text == null || text.isBlank()) return Map.of();
        try { return json.readValue(text, new TypeReference<Map<String, String>>() {}); }
        catch (Exception error) { return Map.of(); }
    }

    private List<ApiAssertionResult> readAssertions(String text) {
        if (text == null || text.isBlank()) return List.of();
        try { return json.readValue(text, new TypeReference<List<ApiAssertionResult>>() {}); }
        catch (Exception error) { return List.of(); }
    }

    private ApiCleanupResult readCleanupResult(String text) {
        if (text == null || text.isBlank()) return null;
        try { return json.readValue(text, ApiCleanupResult.class); } catch (Exception error) { return null; }
    }

    private String write(Object value) {
        try { return json.writeValueAsString(value); } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static Instant toInstant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    @PreDestroy
    public void stop() { workers.shutdown(); }
}
