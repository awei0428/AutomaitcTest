package com.graduation.smartwebtest.execution;

import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.audit.AuditService;
import com.graduation.smartwebtest.auth.AuthContext;
import com.graduation.smartwebtest.casework.CaseResponse;
import com.graduation.smartwebtest.casework.CaseService;
import com.graduation.smartwebtest.casework.CaseStepValidator;
import com.graduation.smartwebtest.casework.TestStep;
import com.graduation.smartwebtest.notify.ReportMailService;
import com.graduation.smartwebtest.project.PageResponse;
import com.graduation.smartwebtest.project.ProjectResponse;
import com.graduation.smartwebtest.project.ProjectService;
import com.graduation.smartwebtest.security.TargetUrlPolicy;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import com.microsoft.playwright.options.WaitUntilState;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class RunService {
    private final RunRepository repository;
    private final CaseService cases;
    private final ProjectService projects;
    private final CaseStepValidator validator;
    private final TargetUrlPolicy urlPolicy;
    private final BrowserActionEngine actions;
    private final ReportAnalysisService reportAnalysis;
    private final ReportMailService mail;
    private final AuditService audit;
    private final Path screenshotRoot;
    private final int failureKeepOpenSeconds;
    private final ConcurrentHashMap<Long, LiveRun> active = new ConcurrentHashMap<>();

    public record CurrentStep(int number, String action) {}
    public record Progress(RunResponse run, CurrentStep currentStep, boolean stopping,
                           List<StepResult> steps, boolean browserOpen, long keepOpenSecondsLeft) {}

    private static final class LiveRun {
        private volatile boolean stopping;
        private volatile CurrentStep currentStep;
        private volatile boolean suspended;
        private volatile long keepOpenUntil;
        private boolean closing;

        synchronized void requestStop() {
            if (!closing) stopping = true;
        }

        synchronized boolean close() {
            closing = true;
            return stopping;
        }
    }

    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(2, 2, 0,
        TimeUnit.SECONDS, new ArrayBlockingQueue<>(8), runnable -> {
            Thread thread = new Thread(runnable, "test-run-worker");
            thread.setDaemon(true);
            return thread;
        });

    public RunService(RunRepository repository, CaseService cases, ProjectService projects,
                      CaseStepValidator validator, TargetUrlPolicy urlPolicy,
                      BrowserActionEngine actions, ReportAnalysisService reportAnalysis,
                      ReportMailService mail, AuditService audit,
                      @Value("${app.reports.screenshot-dir:./data/screenshots}") String screenshotDir,
                      @Value("${app.runs.failure-keep-open-seconds:300}") int failureKeepOpenSeconds) {
        this.repository = repository;
        this.cases = cases;
        this.projects = projects;
        this.validator = validator;
        this.urlPolicy = urlPolicy;
        this.actions = actions;
        this.reportAnalysis = reportAnalysis;
        this.mail = mail;
        this.audit = audit;
        this.screenshotRoot = Paths.get(screenshotDir).toAbsolutePath().normalize();
        this.failureKeepOpenSeconds = Math.max(0, failureKeepOpenSeconds);
    }

    public RunResponse start(long caseId, Integer version, Map<String, String> supplied,
                             boolean visibleBrowser, boolean keepBrowserOpenOnFailure) {
        CaseResponse testCase = cases.get(caseId);
        ProjectResponse project = validateForRun(testCase, version);
        var inputs = resolveTemplates(resolveInputs(testCase, supplied == null ? Map.of() : supplied));
        return launch(testCase, project, inputs, visibleBrowser, keepBrowserOpenOnFailure, null, null);
    }

    /** 批量/分层执行使用：写入分组与批次标签。 */
    public RunResponse startInGroup(long caseId, Integer version, Map<String, String> supplied,
                                    boolean visibleBrowser, boolean keepBrowserOpenOnFailure,
                                    String runGroup, String label) {
        CaseResponse testCase = cases.get(caseId);
        ProjectResponse project = validateForRun(testCase, version);
        var inputs = resolveTemplates(resolveInputs(testCase, supplied == null ? Map.of() : supplied));
        return launch(testCase, project, inputs, visibleBrowser, keepBrowserOpenOnFailure, runGroup, label);
    }

    /** 数据驱动：按用例的 dataSets 逐行启动独立运行，并共享 runGroup 便于分组查询。 */
    public List<RunResponse> startBatch(long caseId, Integer version,
                                        boolean visibleBrowser, boolean keepBrowserOpenOnFailure) {
        CaseResponse testCase = cases.get(caseId);
        ProjectResponse project = validateForRun(testCase, version);
        List<com.graduation.smartwebtest.casework.CaseDataSet> dataSets =
            testCase.dataSets() == null ? List.of() : testCase.dataSets();
        if (dataSets.isEmpty()) {
            var inputs = resolveTemplates(resolveInputs(testCase, Map.of()));
            return List.of(launch(testCase, project, inputs, visibleBrowser, keepBrowserOpenOnFailure, null, null));
        }
        List<Map<String, String>> resolved = new java.util.ArrayList<>();
        for (var dataSet : dataSets) {
            resolved.add(resolveTemplates(resolveInputs(testCase, dataSet.values())));
        }
        String group = java.util.UUID.randomUUID().toString();
        List<RunResponse> runs = new java.util.ArrayList<>();
        for (int index = 0; index < dataSets.size(); index++) {
            runs.add(launch(testCase, project, resolved.get(index), visibleBrowser,
                keepBrowserOpenOnFailure, group, dataSets.get(index).name()));
        }
        return runs;
    }

    private ProjectResponse validateForRun(CaseResponse testCase, Integer version) {
        if (!"READY".equals(testCase.status())) throw new ApiException(HttpStatus.CONFLICT,
            "CASE_NOT_READY", "仅审核通过的用例可以执行");
        if (version != null && version != testCase.version())
            throw new ApiException(HttpStatus.CONFLICT, "CASE_VERSION_CONFLICT", "用例版本已变化，请重新打开后运行");
        ProjectResponse project = projects.get(Long.parseLong(testCase.projectId()));
        if (!"ACTIVE".equals(project.status())) throw new ApiException(HttpStatus.CONFLICT,
            "PROJECT_ARCHIVED", "已归档项目不能执行");
        urlPolicy.validateRequestUrl(testCase.elementMap().pageUrl(), project.baseUrl());
        validator.validate(testCase.steps(), testCase.elementMap(), project.baseUrl());
        return project;
    }

    private RunResponse launch(CaseResponse testCase, ProjectResponse project, Map<String, String> inputs,
                               boolean visibleBrowser, boolean keepBrowserOpenOnFailure,
                               String runGroup, String dataSetName) {
        long caseId = Long.parseLong(testCase.id());
        if (workers.getActiveCount() >= 2 && workers.getQueue().remainingCapacity() == 0) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RUN_BUSY", "执行队列已满");
        }
        closeSuspendedBrowsers();
        long id = repository.queue(testCase, visibleBrowser, inputs, runGroup, dataSetName);
        LiveRun live = new LiveRun();
        active.put(id, live);
        AuthContext.Principal principal = AuthContext.current();
        audit.record("RUN_START", "RUN", id, "启动用例 #" + caseId + "：" + testCase.title() +
            (dataSetName == null ? "" : "（数据行：" + dataSetName + "）") +
            (visibleBrowser ? "（可见运行）" : "（后台运行）"));
        try {
            workers.execute(() -> {
                AuthContext.set(principal);
                try {
                    execute(id, project, testCase, inputs, visibleBrowser, keepBrowserOpenOnFailure, live, principal);
                } finally {
                    active.remove(id);
                    AuthContext.clear();
                }
            });
        } catch (RejectedExecutionException exception) {
            active.remove(id);
            repository.finish(id, 0, 0, "执行队列已满", "任务未启动：执行队列已满");
            audit.record(principal, "RUN_REJECTED", "RUN", id, "执行队列已满，任务未启动");
        }
        return get(id);
    }

    public static Map<String, String> resolveInputs(CaseResponse testCase, Map<String, String> supplied) {
        var prepared = new java.util.LinkedHashMap<String, String>();
        if (testCase.testData() != null) {
            for (var item : testCase.testData()) {
                if (item != null && item.ref() != null && item.value() != null && !item.value().isBlank()) {
                    prepared.put(item.ref(), item.value());
                }
            }
        }
        prepared.putAll(supplied);
        var inputs = new java.util.LinkedHashMap<String, String>();
        var declared = new java.util.HashSet<String>();
        for (TestStep step : testCase.steps()) {
            for (var field : List.of(step.params(), step.expected())) {
                if (!field.has("secretRef")) continue;
                String name = field.path("secretRef").asText();
                declared.add(name);
                if (inputs.containsKey(name)) continue;
                String value = prepared.get(name);
                if (value == null && name.startsWith("TEST_SECRET_")) value = System.getenv(name);
                if (value == null || value.isBlank() || value.length() > 500)
                    throw new ApiException(HttpStatus.BAD_REQUEST, "RUN_INPUT_REQUIRED",
                        "缺少测试数据或数据长度超出限制：" + name);
                inputs.put(name, value);
            }
        }
        if (!declared.containsAll(supplied.keySet()))
            throw new ApiException(HttpStatus.BAD_REQUEST, "RUN_INPUT_UNKNOWN", "包含当前用例没有声明的测试数据");
        return Map.copyOf(inputs);
    }

    /** 解析 {{randomEmail}}、{{lastRun:用例ID:变量}} 等模板；同一运行内只解析一次。 */
    private Map<String, String> resolveTemplates(Map<String, String> inputs) {
        var resolved = new java.util.LinkedHashMap<String, String>();
        for (var entry : inputs.entrySet()) {
            try {
                String value = com.graduation.smartwebtest.casework.TestDataTemplates
                    .resolve(entry.getValue(), this::resolveLastRun);
                if (value == null || value.isBlank() || value.length() > 500) {
                    throw new IllegalArgumentException("测试数据长度不合法：" + entry.getKey());
                }
                resolved.put(entry.getKey(), value);
            } catch (IllegalArgumentException error) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "TEST_DATA_TEMPLATE_INVALID",
                    "测试数据模板解析失败（" + entry.getKey() + "）：" + error.getMessage());
            }
        }
        return Map.copyOf(resolved);
    }

    private String resolveLastRun(String spec) {
        String[] parts = spec.split(":", 2);
        long caseId = Long.parseLong(parts[0]);
        String ref = parts[1];
        cases.get(caseId); // 校验用例属于当前工作空间
        return repository.latestResolvedInput(caseId, ref).orElseThrow(() ->
            new ApiException(HttpStatus.CONFLICT, "RUN_VARIABLE_MISSING",
                "找不到用例 #" + caseId + " 之前运行的测试数据：" + ref + "；请先成功运行该用例"));
    }

    public Map<String, String> variables(long runId) {
        get(runId);
        return repository.resolvedInputs(runId);
    }

    public RunResponse get(long id) {
        RunResponse result = repository.find(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
            "RUN_NOT_FOUND", "执行任务不存在"));
        projects.get(Long.parseLong(result.projectId()));
        return result;
    }

    public Progress progress(long id) {
        RunResponse run = get(id);
        LiveRun live = active.get(id);
        long remaining = live == null || !live.suspended ? 0
            : Math.max(0, (live.keepOpenUntil - System.currentTimeMillis() + 999) / 1000);
        return new Progress(run, live == null ? null : live.currentStep,
            live != null && live.stopping, repository.steps(id),
            live != null && live.suspended, remaining);
    }

    public Progress requestStop(long id) {
        RunResponse run = get(id);
        LiveRun live = active.get(id);
        if (live != null) {
            boolean wasSuspended = live.suspended;
            live.requestStop();
            if (wasSuspended) audit.record("RUN_BROWSER_CLOSE", "RUN", id, "手动关闭失败现场浏览器");
            else audit.record("RUN_STOP", "RUN", id, "请求停止执行任务");
        }
        return progress(id);
    }

    public PageResponse<RunResponse> list(long projectId, int page, int size) {
        projects.get(projectId);
        if (page < 1 || page > 10000 || size < 1 || size > 100) throw new ApiException(
            HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "分页参数超出范围");
        return repository.list(projectId, page, size);
    }

    public ReportResponse report(long id) {
        RunResponse run = get(id);
        if (run.finishedAt() == null) throw new ApiException(HttpStatus.CONFLICT,
            "RUN_NOT_FINISHED", "任务尚未完成");
        return repository.report(id).orElseThrow(() -> new ApiException(
            HttpStatus.NOT_FOUND, "REPORT_NOT_FOUND", "报告不存在"));
    }

    public byte[] screenshot(long runId, String name) {
        get(runId);
        if (!name.matches("step-[1-9][0-9]?\\.png") || repository.steps(runId).stream()
            .noneMatch(step -> ("/api/v1/runs/" + runId + "/screenshots/" + name)
                .equals(step.screenshotUrl()))) {
            throw new ApiException(HttpStatus.NOT_FOUND, "SCREENSHOT_NOT_FOUND", "截图不存在");
        }
        Path path = screenshotRoot.resolve(Long.toString(runId)).resolve(name).normalize();
        if (!path.startsWith(screenshotRoot)) throw new ApiException(HttpStatus.NOT_FOUND,
            "SCREENSHOT_NOT_FOUND", "截图不存在");
        try {
            return Files.readAllBytes(path);
        } catch (IOException exception) {
            throw new ApiException(HttpStatus.NOT_FOUND, "SCREENSHOT_NOT_FOUND", "截图不存在");
        }
    }

    private void execute(long id, ProjectResponse project, CaseResponse testCase, Map<String, String> inputs,
                         boolean visibleBrowser, boolean keepBrowserOpenOnFailure, LiveRun live,
                         AuthContext.Principal principal) {
        if (live.stopping) {
            live.close();
            repository.finish(id, 0, 0, null, "任务在浏览器启动前停止", true);
            audit.record(principal, "RUN_CANCELLED", "RUN", id, "任务在浏览器启动前停止");
            return;
        }
        repository.start(id);
        int passed = 0;
        int failed = 0;
        String failure = null;
        Page page = null;
        boolean finished = false;
        try (Playwright playwright = Playwright.create()) {
            Browser browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(!visibleBrowser));
            try {
                BrowserContext context = browser.newContext(new Browser.NewContextOptions()
                    .setServiceWorkers(ServiceWorkerPolicy.BLOCK).setAcceptDownloads(false));
                try {
                    context.route("**/*", route -> {
                        try {
                            urlPolicy.validateRequestUrl(route.request().url(), project.baseUrl());
                            route.resume();
                        } catch (RuntimeException exception) {
                            route.abort();
                        }
                    });
                    if (live.stopping) return;
                    page = context.newPage();
                    page.setDefaultTimeout(5000);
                    if (visibleBrowser) page.bringToFront();
                    page.navigate(urlPolicy.validatePagePath(project.baseUrl(), testCase.pagePath()),
                        new Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED)
                            .setTimeout(15_000));
                    for (int index = 0; index < testCase.steps().size(); index++) {
                        if (live.stopping) break;
                        TestStep step = testCase.steps().get(index);
                        live.currentStep = new CurrentStep(index + 1, step.action());
                        if (visibleBrowser) page.waitForTimeout(650);
                        if (live.stopping) break;
                        long started = System.nanoTime();
                        try {
                            actions.execute(page, step, testCase.elementMap(), project.baseUrl(), inputs);
                            passed++;
                            repository.addStep(id, index + 1, step.action(), step.targetElementId(),
                                "PASSED", elapsed(started), "浏览器操作与断言通过", null,
                                safePageUrl(page), expectedSummary(step), "已满足预期", null);
                            live.currentStep = null;
                        } catch (RuntimeException | AssertionError exception) {
                            failed++;
                            failure = "第 " + (index + 1) + " 步 " + step.action() + " 失败：" +
                                redact(safeReason(exception), inputs);
                            String screenshot = capture(page, id, index + 1);
                            String actual = exception instanceof BrowserActionEngine.TestAssertionError assertion
                                ? redact(assertion.actual(), inputs)
                                : inputs.isEmpty() ? safeReason(exception)
                                : "含私密测试数据，页面文本已隐藏；请查看失败截图";
                            repository.addStep(id, index + 1, step.action(), step.targetElementId(),
                                "FAILED", elapsed(started), failure, screenshot,
                                safePageUrl(page),
                                exception instanceof BrowserActionEngine.TestAssertionError assertion
                                    ? assertion.expected() : expectedSummary(step),
                                actual,
                                exception instanceof AssertionError ? "ASSERTION" :
                                    exception instanceof IllegalStateException ? "LOCATOR" : "ACTION");
                            live.currentStep = null;
                            break;
                        }
                    }
                    if (!live.stopping && failure != null && visibleBrowser && keepBrowserOpenOnFailure
                        && failureKeepOpenSeconds > 0) {
                        finish(id, testCase, passed, failed, failure, false, principal);
                        finished = true;
                        suspendBrowser(id, live, principal);
                    }
                } finally {
                    context.close();
                }
            } finally {
                browser.close();
            }
        } catch (RuntimeException exception) {
            failure = visibleBrowser && page == null ? "无法打开可见 Chromium，请在启动 WebTest 的桌面会话查看浏览器" :
                "浏览器启动或页面加载失败：" + redact(safeReason(exception), inputs);
        } finally {
            boolean cancelled = live.close();
            if (!finished) finish(id, testCase, passed, failed, failure, cancelled, principal);
            live.suspended = false;
        }
    }

    private void finish(long id, CaseResponse testCase, int passed, int failed, String failure,
                        boolean cancelled, AuthContext.Principal principal) {
        String summary = cancelled ? "用户停止了任务，已完成 " + (passed + failed) + " 个步骤" :
            failure == null ? "全部 " + passed + " 个步骤通过" :
            passed + " 个步骤通过，" + failed + " 个步骤失败；" + failure;
        repository.finish(id, passed, failed, failure, summary, cancelled);
        audit.record(principal, "RUN_FINISH", "RUN", id, "用例 #" + testCase.id() + " " + summary);
        if (!cancelled) {
            reportAnalysis.queueAfterRun(id, principal);
            mail.queueAfterRun(id, principal);
        }
    }

    private void suspendBrowser(long id, LiveRun live, AuthContext.Principal principal) {
        live.suspended = true;
        live.keepOpenUntil = System.currentTimeMillis() + failureKeepOpenSeconds * 1000L;
        audit.record(principal, "RUN_BROWSER_KEEP", "RUN", id,
            "测试失败，浏览器现场保留 " + failureKeepOpenSeconds + " 秒，可手动关闭");
        try {
            while (!live.stopping && System.currentTimeMillis() < live.keepOpenUntil) {
                Thread.sleep(250);
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        } finally {
            live.suspended = false;
        }
    }

    private void closeSuspendedBrowsers() {
        for (LiveRun live : active.values()) {
            if (live.suspended) live.stopping = true;
        }
    }

    private String capture(Page page, long runId, int index) {
        String name = "step-" + index + ".png";
        try {
            Path dir = screenshotRoot.resolve(Long.toString(runId));
            Files.createDirectories(dir);
            page.screenshot(new Page.ScreenshotOptions().setPath(dir.resolve(name)).setFullPage(true));
            return name;
        } catch (RuntimeException | IOException exception) {
            return null;
        }
    }

    private static String redact(String value, Map<String, String> inputs) {
        if (value == null) return null;
        String result = value;
        for (String secret : inputs.values()) {
            if (secret != null && secret.length() >= 4) result = result.replace(secret, "******");
        }
        return result;
    }

    private static String safeReason(Throwable exception) {
        if (exception instanceof BrowserActionEngine.TestAssertionError)
            return exception.getMessage();
        if (exception instanceof AssertionError) return "断言与实际页面不符";
        if (exception instanceof IllegalStateException && exception.getMessage() != null &&
            (exception.getMessage().startsWith("元素定位失效") ||
             exception.getMessage().startsWith("当前页面与元素所属页面不符"))) return exception.getMessage();
        if (exception instanceof IllegalStateException && exception.getMessage() != null &&
            exception.getMessage().startsWith("测试凭证未配置")) return exception.getMessage();
        return "浏览器操作未完成或页面元素不可用";
    }

    private static String expectedSummary(TestStep step) {
        String kind = step.expected().path("kind").asText("none");
        if (kind.equals("fieldValue")) return "输入值已隐藏";
        String value = step.expected().path("value").asText("");
        if (value.isBlank()) return kind;
        return kind + "：" + (value.length() > 180 ? value.substring(0, 180) + "…" : value);
    }

    private static String safePageUrl(Page page) {
        if (page == null) return null;
        try {
            var uri = java.net.URI.create(page.url());
            return uri.getScheme() + "://" + uri.getAuthority() + uri.getRawPath();
        } catch (RuntimeException error) { return null; }
    }

    private static long elapsed(long started) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }

    @PostConstruct
    public void recoverInterrupted() { repository.recoverInterrupted(); }

    @PreDestroy
    public void stop() {
        closeSuspendedBrowsers();
        workers.shutdown();
    }
}
