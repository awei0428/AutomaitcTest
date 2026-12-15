package com.graduation.smartwebtest.scenario;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.auth.AuthContext;
import com.graduation.smartwebtest.casework.CaseResponse;
import com.graduation.smartwebtest.casework.CaseService;
import com.graduation.smartwebtest.casework.CaseStepValidator;
import com.graduation.smartwebtest.casework.TestDataTemplates;
import com.graduation.smartwebtest.casework.TestStep;
import com.graduation.smartwebtest.execution.BrowserActionEngine;
import com.graduation.smartwebtest.execution.RunService;
import com.graduation.smartwebtest.project.ProjectResponse;
import com.graduation.smartwebtest.project.ProjectService;
import com.graduation.smartwebtest.security.TargetUrlPolicy;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.options.WaitUntilState;
import jakarta.annotation.PreDestroy;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;

/** 场景执行器：一个浏览器上下文内顺序执行阶段，阶段可引用用例或清空会话。 */
@Service
public class ScenarioRunService {
    private static final Logger log = LoggerFactory.getLogger(ScenarioRunService.class);
    private final JdbcTemplate jdbc;
    private final ScenarioService scenarios;
    private final CaseService cases;
    private final ProjectService projects;
    private final CaseStepValidator validator;
    private final BrowserActionEngine actions;
    private final TargetUrlPolicy urlPolicy;
    private final ObjectMapper json;
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(4), runnable -> {
            Thread thread = new Thread(runnable, "scenario-run-worker");
            thread.setDaemon(true);
            return thread;
        });
    private final Map<Long, LiveRun> active = new java.util.concurrent.ConcurrentHashMap<>();

    public ScenarioRunService(JdbcTemplate jdbc, ScenarioService scenarios, CaseService cases,
                              ProjectService projects, CaseStepValidator validator,
                              BrowserActionEngine actions, TargetUrlPolicy urlPolicy, ObjectMapper json) {
        this.jdbc = jdbc;
        this.scenarios = scenarios;
        this.cases = cases;
        this.projects = projects;
        this.validator = validator;
        this.actions = actions;
        this.urlPolicy = urlPolicy;
        this.json = json;
    }

    public record RunView(String id, String scenarioId, String projectId, String status,
                          int passedStages, int failedStages, String error,
                          Instant createdAt, Instant startedAt, Instant finishedAt) {}
    public record StepResult(int stepIndex, String action, String status, long durationMs,
                             String message, String pageUrl) {}
    public record StageResult(int stageIndex, String type, String caseId, String caseTitle,
                              String status, String message, Map<String, String> inputs,
                              List<StepResult> steps, Instant startedAt, Instant finishedAt) {}
    public record Progress(RunView run, int currentStage, String currentStageName,
                           boolean stopping, List<StageResult> stages) {}

    private static final class LiveRun {
        private volatile boolean stopping;
        private volatile int currentStage;
        private volatile String currentStageName;
        private boolean closing;
        synchronized void requestStop() { if (!closing) stopping = true; }
        synchronized boolean close() { closing = true; return stopping; }
    }

    public RunView start(long scenarioId) {
        ScenarioService.ScenarioView scenario = scenarios.get(scenarioId);
        if (!"ACTIVE".equals(scenario.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "SCENARIO_ARCHIVED", "已归档场景不能执行");
        }
        if (scenario.stages().isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "场景没有阶段");
        }
        ProjectResponse project = projects.get(Long.parseLong(scenario.projectId()));
        if (!"ACTIVE".equals(project.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "PROJECT_ARCHIVED", "已归档项目不能执行");
        }
        for (var stage : scenario.stages()) {
            if ("CASE".equals(stage.type())) {
                CaseResponse testCase = cases.get(Long.parseLong(stage.caseId()));
                if (!"READY".equals(testCase.status())) {
                    throw new ApiException(HttpStatus.CONFLICT, "CASE_NOT_READY",
                        "阶段 " + stage.index() + " 的用例未审核：" + testCase.title());
                }
            }
        }
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement(
                "INSERT INTO scenario_run(scenario_id,project_id,status,created_at) " +
                "VALUES (?,?,'QUEUED',UTC_TIMESTAMP(3))", java.sql.Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, scenarioId);
            statement.setLong(2, Long.parseLong(scenario.projectId()));
            return statement;
        }, keys);
        long runId = keys.getKey().longValue();
        LiveRun live = new LiveRun();
        active.put(runId, live);
        AuthContext.Principal principal = AuthContext.current();
        try {
            workers.execute(() -> {
                AuthContext.set(principal);
                try {
                    execute(runId, scenario, project, live);
                } finally {
                    active.remove(runId);
                    AuthContext.clear();
                }
            });
        } catch (RejectedExecutionException error) {
            active.remove(runId);
            finish(runId, "FAILED", 0, 0, "场景执行队列已满");
        }
        return getRun(runId);
    }

    public Progress progress(long runId) {
        RunView run = getRun(runId);
        LiveRun live = active.get(runId);
        return new Progress(run, live == null ? 0 : live.currentStage,
            live == null ? null : live.currentStageName,
            live != null && live.stopping, stages(runId));
    }

    public Progress requestStop(long runId) {
        getRun(runId);
        LiveRun live = active.get(runId);
        if (live != null) live.requestStop();
        return progress(runId);
    }

    public RunView getRun(long runId) {
        Map<String, Object> row = jdbc.query("SELECT * FROM scenario_run WHERE id=?", rs -> {
            if (!rs.next()) return null;
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("id", rs.getLong("id"));
            values.put("scenario_id", rs.getLong("scenario_id"));
            values.put("project_id", rs.getLong("project_id"));
            values.put("status", rs.getString("status"));
            values.put("passed_stages", rs.getInt("passed_stages"));
            values.put("failed_stages", rs.getInt("failed_stages"));
            values.put("error", rs.getString("error"));
            values.put("created_at", rs.getObject("created_at", LocalDateTime.class));
            values.put("started_at", rs.getObject("started_at", LocalDateTime.class));
            values.put("finished_at", rs.getObject("finished_at", LocalDateTime.class));
            return values;
        }, runId);
        if (row == null) throw new ApiException(HttpStatus.NOT_FOUND, "SCENARIO_RUN_NOT_FOUND", "场景执行不存在");
        projects.get((Long) row.get("project_id"));
        return new RunView(Long.toString(runId), Long.toString((Long) row.get("scenario_id")),
            Long.toString((Long) row.get("project_id")), (String) row.get("status"),
            (Integer) row.get("passed_stages"), (Integer) row.get("failed_stages"),
            (String) row.get("error"), toInstant((LocalDateTime) row.get("created_at")),
            toInstant((LocalDateTime) row.get("started_at")),
            toInstant((LocalDateTime) row.get("finished_at")));
    }

    private void execute(long runId, ScenarioService.ScenarioView scenario,
                         ProjectResponse project, LiveRun live) {
        jdbc.update("UPDATE scenario_run SET status='RUNNING', started_at=UTC_TIMESTAMP(3) WHERE id=?", runId);
        int passed = 0;
        int failed = 0;
        String error = null;
        Map<Integer, Map<String, String>> stageVariables = new LinkedHashMap<>();
        try (Playwright playwright = Playwright.create()) {
            Browser browser = playwright.chromium().launch();
            BrowserContext context = browser.newContext(new Browser.NewContextOptions()
                .setServiceWorkers(com.microsoft.playwright.options.ServiceWorkerPolicy.BLOCK)
                .setAcceptDownloads(false));
            try {
                context.route("**/*", route -> {
                    try {
                        urlPolicy.validateRequestUrl(route.request().url(), project.baseUrl());
                        route.resume();
                    } catch (RuntimeException exception) { route.abort(); }
                });
                Page page = context.newPage();
                for (var stage : scenario.stages()) {
                    if (live.stopping) break;
                    live.currentStage = stage.index();
                    live.currentStageName = "RESET".equals(stage.type()) ? "重置会话"
                        : stage.caseTitle() == null ? "用例 #" + stage.caseId() : stage.caseTitle();
                    Instant startedAt = Instant.now();
                    List<StepResult> stepResults = new ArrayList<>();
                    Map<String, String> inputs = Map.of();
                    String message = null;
                    boolean stagePassed;
                    if ("RESET".equals(stage.type())) {
                        context.clearCookies();
                        try {
                            page.evaluate("() => { localStorage.clear(); sessionStorage.clear(); }");
                        } catch (PlaywrightException ignored) { }
                        page.navigate(project.baseUrl(), new Page.NavigateOptions()
                            .setWaitUntil(WaitUntilState.DOMCONTENTLOADED).setTimeout(15_000));
                        stagePassed = true;
                        message = "已清空浏览器 Cookie 与本地存储";
                    } else {
                        CaseResponse testCase = cases.get(Long.parseLong(stage.caseId()));
                        try {
                            validator.validate(testCase.steps(), testCase.elementMap(), project.baseUrl());
                            inputs = resolveCaseInputs(testCase, stageVariables);
                            if (testCase.steps().isEmpty() || !"goto".equals(testCase.steps().get(0).action())) {
                                page.navigate(urlPolicy.validatePagePath(project.baseUrl(), testCase.pagePath()),
                                    new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED)
                                        .setTimeout(15_000));
                            }
                            stagePassed = true;
                            for (int index = 0; index < testCase.steps().size(); index++) {
                                if (live.stopping) { stagePassed = false; message = "执行被手动停止"; break; }
                                TestStep step = testCase.steps().get(index);
                                long started = System.nanoTime();
                                try {
                                    actions.execute(page, step, testCase.elementMap(), project.baseUrl(), inputs);
                                    stepResults.add(new StepResult(index + 1, step.action(), "PASSED",
                                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started),
                                        "浏览器操作与断言通过", safeUrl(page)));
                                } catch (RuntimeException | AssertionError exception) {
                                    stepResults.add(new StepResult(index + 1, step.action(), "FAILED",
                                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started),
                                        safeMessage(exception), safeUrl(page)));
                                    stagePassed = false;
                                    message = "第 " + (index + 1) + " 步 " + step.action() + " 失败："
                                        + safeMessage(exception);
                                    break;
                                }
                            }
                        } catch (RuntimeException exception) {
                            stagePassed = false;
                            message = safeMessage(exception);
                        }
                        stageVariables.put(stage.index(), inputs);
                    }
                    if (stagePassed) passed++; else failed++;
                    insertStageResult(runId, stage, stagePassed ? "PASSED" : "FAILED", message,
                        inputs, stepResults, startedAt);
                    if (!stagePassed && "STOP".equals(stage.failurePolicy())) {
                        error = "阶段 " + stage.index() + " 失败：" + message;
                        break;
                    }
                }
            } finally {
                context.close();
                browser.close();
            }
        } catch (PlaywrightException exception) {
            error = "场景浏览器执行失败：" + exception.getMessage();
        } catch (RuntimeException exception) {
            log.warn("场景执行异常 scenarioRun={}", runId, exception);
            error = "场景执行异常：" + exception.getMessage();
        } finally {
            boolean stopped = live.close();
            String status = stopped ? "CANCELLED" : failed > 0 ? "FAILED" : "PASSED";
            finish(runId, status, passed, failed, error);
            active.remove(runId);
        }
    }

    private Map<String, String> resolveCaseInputs(CaseResponse testCase,
                                                  Map<Integer, Map<String, String>> stageVariables) {
        Map<String, String> raw = RunService.resolveInputs(testCase, Map.of());
        Map<String, String> resolved = new LinkedHashMap<>();
        for (var entry : raw.entrySet()) {
            String value = entry.getValue();
            value = replaceStageReferences(value, stageVariables);
            try {
                value = TestDataTemplates.resolve(value, spec -> {
                    throw new IllegalArgumentException("场景内不支持 lastRun 模板：" + spec);
                });
            } catch (IllegalArgumentException error) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "TEST_DATA_TEMPLATE_INVALID",
                    "阶段测试数据解析失败（" + entry.getKey() + "）：" + error.getMessage());
            }
            resolved.put(entry.getKey(), value);
        }
        return Map.copyOf(resolved);
    }

    private static String replaceStageReferences(String value,
                                                 Map<Integer, Map<String, String>> stageVariables) {
        if (value == null) return null;
        var matcher = java.util.regex.Pattern.compile(
            "\\{\\{stage:(\\d+):((?:RUN_INPUT_|TEST_SECRET_)[A-Z0-9_]{1,48})\\}\\}").matcher(value);
        StringBuffer output = new StringBuffer();
        while (matcher.find()) {
            int stage = Integer.parseInt(matcher.group(1));
            String ref = matcher.group(2);
            String replacement = stageVariables.getOrDefault(stage, Map.of()).get(ref);
            if (replacement == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "STAGE_VARIABLE_MISSING",
                    "引用了阶段 " + stage + " 的测试数据 " + ref + "，但该阶段没有产生该值");
            }
            matcher.appendReplacement(output, java.util.regex.Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(output);
        return output.toString();
    }

    private void insertStageResult(long runId, ScenarioService.StageView stage, String status,
                                   String message, Map<String, String> inputs,
                                   List<StepResult> steps, Instant startedAt) {
        jdbc.update("INSERT INTO scenario_stage_result(scenario_run_id,stage_index,stage_type,case_id," +
                "case_title,status,message,resolved_inputs,steps,started_at,finished_at) " +
                "VALUES (?,?,?,?,?,?,?,?,?,?,UTC_TIMESTAMP(3))",
            runId, stage.index(), stage.type(),
            stage.caseId() == null ? null : Long.parseLong(stage.caseId()),
            stage.caseTitle(), status, truncate(message, 1000), serialize(inputs), serialize(steps),
            java.sql.Timestamp.valueOf(LocalDateTime.ofInstant(startedAt, ZoneOffset.UTC)));
    }

    private List<StageResult> stages(long runId) {
        return jdbc.query("SELECT * FROM scenario_stage_result WHERE scenario_run_id=? ORDER BY stage_index",
            (rs, n) -> new StageResult(rs.getInt("stage_index"), rs.getString("stage_type"),
                rs.getObject("case_id") == null ? null : Long.toString(rs.getLong("case_id")),
                rs.getString("case_title"), rs.getString("status"), rs.getString("message"),
                readMap(rs.getString("resolved_inputs")), readSteps(rs.getString("steps")),
                toInstant(rs.getObject("started_at", LocalDateTime.class)),
                toInstant(rs.getObject("finished_at", LocalDateTime.class))), runId);
    }

    private void finish(long runId, String status, int passed, int failed, String error) {
        jdbc.update("UPDATE scenario_run SET status=?, passed_stages=?, failed_stages=?, error=?, " +
            "finished_at=UTC_TIMESTAMP(3) WHERE id=?", status, passed, failed, truncate(error, 1000), runId);
    }

    private String serialize(Object value) {
        try { return json.writeValueAsString(value); } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private Map<String, String> readMap(String text) {
        if (text == null || text.isBlank()) return Map.of();
        try {
            return json.readValue(text, new com.fasterxml.jackson.core.type.TypeReference<Map<String, String>>() {});
        } catch (Exception error) { return Map.of(); }
    }

    private List<StepResult> readSteps(String text) {
        if (text == null || text.isBlank()) return List.of();
        try {
            return json.readValue(text,
                new com.fasterxml.jackson.core.type.TypeReference<List<StepResult>>() {});
        } catch (Exception error) { return List.of(); }
    }

    private static String safeUrl(Page page) {
        try {
            var uri = java.net.URI.create(page.url());
            return uri.getScheme() + "://" + uri.getAuthority() + uri.getRawPath();
        } catch (RuntimeException error) { return null; }
    }

    private static String safeMessage(Throwable error) {
        String message = error.getMessage();
        return truncate(message == null ? error.getClass().getSimpleName() : message, 1000);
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
