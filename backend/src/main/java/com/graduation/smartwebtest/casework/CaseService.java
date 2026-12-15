package com.graduation.smartwebtest.casework;

import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.audit.AuditService;
import com.graduation.smartwebtest.dom.DomScanResponse;
import com.graduation.smartwebtest.dom.DomScanService;
import com.graduation.smartwebtest.project.PageResponse;
import com.graduation.smartwebtest.project.ProjectResponse;
import com.graduation.smartwebtest.project.ProjectService;
import com.graduation.smartwebtest.security.TargetUrlPolicy;
import com.graduation.smartwebtest.settings.SettingsService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class CaseService {
    private static final Set<String> CASE_TYPES = Set.of("FUNCTIONAL", "NEGATIVE", "BOUNDARY", "FLOW",
        "SECURITY", "ACCESSIBILITY", "COMPATIBILITY", "USABILITY");
    private static final Set<String> TECHNIQUES = Set.of("EQUIVALENCE", "BOUNDARY", "DECISION_TABLE",
        "STATE_TRANSITION", "PAIRWISE", "ERROR_GUESSING", "CHECKLIST", "SCENARIO");
    private static final Set<String> PRIORITIES = Set.of("P0", "P1", "P2");

    private final CaseRepository repository;
    private final ProjectService projectService;
    private final DomScanService domScanService;
    private final CaseStepValidator validator;
    private final CaseGenerationParser parser;
    private final OpenAiCompatibleClient aiClient;
    private final TargetUrlPolicy targetUrlPolicy;
    private final TransactionTemplate transactions;
    private final SettingsService settings;
    private final AuditService audit;

    public CaseService(CaseRepository repository, ProjectService projectService, DomScanService domScanService,
                       CaseStepValidator validator, CaseGenerationParser parser,
                       OpenAiCompatibleClient aiClient, TargetUrlPolicy targetUrlPolicy,
                       TransactionTemplate transactions, SettingsService settings, AuditService audit) {
        this.repository = repository;
        this.projectService = projectService;
        this.domScanService = domScanService;
        this.validator = validator;
        this.parser = parser;
        this.aiClient = aiClient;
        this.targetUrlPolicy = targetUrlPolicy;
        this.transactions = transactions;
        this.settings = settings;
        this.audit = audit;
    }

    public record CaseDeleteResult(int deleted, int skipped) {}
    public record BatchDeleteRequest(List<Long> caseIds) {}

    @Transactional
    public CaseResponse createManual(long projectId, CaseRequest request) {
        CaseResponse created = createDraft(projectId, request, "MANUAL");
        audit.record("CASE_CREATE", "CASE", created.id(), "新建手工用例：" + created.title());
        return created;
    }

    @Transactional
    public CaseResponse importFromAgent(long projectId, CaseRequest request) {
        CaseResponse created = createDraft(projectId, request, "MCP");
        audit.record("CASE_IMPORT", "CASE", created.id(), "通过 MCP 导入用例：" + created.title());
        return created;
    }

    @Transactional
    public CaseResponse createGenerated(long projectId, CaseRequest request) {
        CaseResponse created = createDraft(projectId, request, "GENERATED");
        audit.record("CASE_GENERATED", "CASE", created.id(), "规则生成用例：" + created.title());
        return created;
    }

    public void validateAgentDraft(long projectId, CaseRequest request) {
        validateDraft(projectId, request);
    }

    private CaseResponse createDraft(long projectId, CaseRequest request, String source) {
        DomScanResponse snapshot = validateDraft(projectId, request);
        long id = repository.create(projectId, title(request.title()), requirement(request.requirementText()),
            request.pagePath(), snapshot, request.steps(), normalizeCoverage(request.coverage()),
            normalizeTestData(request.testData()), normalizeDataSets(request.dataSets(), request.steps()), source);
        return get(id);
    }

    private DomScanResponse validateDraft(long projectId, CaseRequest request) {
        ProjectResponse project = activeProject(projectId);
        DomScanResponse entry = currentSnapshot(projectId, request.pagePath());
        DomScanResponse snapshot = flowSnapshot(projectId, project.baseUrl(), entry, request.additionalPages());
        validateCoverage(request.coverage());
        validateTestDataReferences(request.steps(), normalizeTestData(request.testData()));
        normalizeDataSets(request.dataSets(), request.steps());
        validator.validate(request.steps(), snapshot, project.baseUrl());
        return snapshot;
    }

    /** 读取多个已扫描页面并合并为跨页上下文（起始页元素前缀 P1_，后续页 P2_/P3_）。 */
    public DomScanResponse flowContext(long projectId, List<String> pagePaths) {
        if (pagePaths == null || pagePaths.isEmpty() || pagePaths.size() > 3) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "请提供 1 到 3 个已扫描页面");
        }
        ProjectResponse project = activeProject(projectId);
        DomScanResponse entry = currentSnapshot(projectId, pagePaths.get(0));
        return flowSnapshot(projectId, project.baseUrl(), entry, pagePaths.subList(1, pagePaths.size()));
    }

    public List<ProjectResponse> listProjects() {
        return projectService.listActiveVisible();
    }

    public GeneratedCasesResponse generate(long projectId, CaseGenerateRequest request) {
        ProjectResponse project = activeProject(projectId);
        SettingsService.AiConfig ai = settings.config();
        if (!ai.configured()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
            "AI_NOT_CONFIGURED", "大模型接口尚未配置");
        int maxCases = request.maxCases() == null ? ai.maxCases() : request.maxCases();
        if (maxCases < 1 || maxCases > 3) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "maxCases 必须在 1 到 3 之间");
        }
        DomScanResponse snapshot = request.pagePath() == null
            ? domScanService.getSnapshot(projectId)
            : domScanService.getSnapshot(projectId, request.pagePath());
        snapshot = flowSnapshot(projectId, project.baseUrl(), snapshot, request.additionalPages());
        String requirement = requirement(request.requirementText());
        byte[] screenshot = ai.visionEnabled() ? domScanService.captureForAi(projectId, snapshot.pagePath()) : null;
        var approvedRefs = new java.util.HashSet<String>();
        var refPattern = java.util.regex.Pattern.compile("\\bTEST_SECRET_[A-Z0-9_]{1,48}\\b");
        refPattern.matcher(requirement).results().forEach(match -> approvedRefs.add(match.group()));
        if (request.history() != null) request.history().stream().filter(turn -> "user".equals(turn.role()))
            .flatMap(turn -> refPattern.matcher(turn.content()).results())
            .forEach(match -> approvedRefs.add(match.group()));
        List<CaseGenerationParser.Draft> drafts = generateDrafts(
            request, snapshot, project.baseUrl(), requirement, maxCases, screenshot, approvedRefs);
        DomScanResponse caseSnapshot = snapshot;
        List<CaseSummary> saved = transactions.execute(status -> {
            List<CaseSummary> result = new ArrayList<>();
            for (CaseGenerationParser.Draft draft : drafts) {
                List<CaseTestData> testData = normalizeTestData(draft.testData());
                validateTestDataReferences(draft.steps(), testData);
                long id = repository.create(projectId, title(draft.title()), requirement,
                    draft.pagePath(), caseSnapshot, draft.steps(), null, testData, null, "AI");
                result.add(get(id).summary());
            }
            return result;
        });
        audit.record("CASE_GENERATE", "PROJECT", projectId,
            "模型生成 " + saved.size() + " 条待审核用例：" + saved.stream().map(CaseSummary::title).toList());
        return new GeneratedCasesResponse(saved, List.of());
    }

    private List<CaseGenerationParser.Draft> generateDrafts(CaseGenerateRequest request,
            DomScanResponse snapshot, String baseUrl, String requirement, int maxCases,
            byte[] screenshot, Set<String> approvedRefs) {
        String correction = null;
        for (int attempt = 0; ; attempt++) {
            try {
                var drafts = parser.parse(aiClient.generate(requirement, snapshot, maxCases,
                    screenshot, request.history(), correction), maxCases);
                validateDrafts(drafts, snapshot, baseUrl, approvedRefs);
                return drafts;
            } catch (ApiException error) {
                if (attempt != 0 || !Set.of("INVALID_MODEL_OUTPUT", "INVALID_TEST_CASE",
                    "SECRET_REFERENCE_UNCONFIRMED", "AI_RESPONSE_INVALID", "VALIDATION_ERROR").contains(error.code())) throw error;
                correction = error.getMessage();
            }
        }
    }

    private void validateDrafts(List<CaseGenerationParser.Draft> drafts, DomScanResponse snapshot,
                                String baseUrl, Set<String> approvedRefs) {
        for (CaseGenerationParser.Draft draft : drafts) {
            if (!draft.pagePath().equals(snapshot.pagePath())) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_MODEL_OUTPUT", "模型页面路径与快照不一致");
            }
            validator.validate(draft.steps(), snapshot, baseUrl);
            validateUrlAssertions(draft.steps(), draft.pagePath());
            validateTestDataReferences(draft.steps(), normalizeTestData(draft.testData()));
            for (TestStep step : draft.steps()) {
                String reference = step.params().path("secretRef").asText();
                if (reference.startsWith("TEST_SECRET_") && !approvedRefs.contains(reference))
                    throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "SECRET_REFERENCE_UNCONFIRMED",
                        "模型生成了未经指定的密码引用。请在对话中明确提供 TEST_SECRET_ 变量名后重试");
            }
        }
    }

    /**
     * 模型经常把"登录后应进入账户中心"写成 URL 断言，但真实站点可能先回首页。要求 URL 断言
     * 必须由已选页面或显式 goto 支撑，否则要求模型改为断言登录后可见文案。
     */
    private void validateUrlAssertions(List<TestStep> steps, String startPagePath) {
        List<String> reachable = new ArrayList<>();
        reachable.add(startPagePath == null ? "/" : startPagePath);
        for (int index = 0; index < steps.size(); index++) {
            TestStep step = steps.get(index);
            if ("goto".equals(step.action())) {
                String path = step.params().path("path").asText("");
                if (!path.isBlank()) reachable.add(path);
            }
            String expected = null;
            if ("assertUrlContains".equals(step.action())) expected = step.params().path("value").asText("");
            else if ("urlContains".equals(step.expected().path("kind").asText()))
                expected = step.expected().path("value").asText("");
            if (expected == null || expected.isBlank()) continue;
            final String target = expected;
            boolean supported = reachable.stream().anyMatch(path -> coversPath(path, target));
            if (!supported) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_TEST_CASE",
                    "第 " + (index + 1) + " 步的 URL 断言 \"" + expected + "\" 之前没有 goto 到该页面，" +
                        "被测站点不一定会自动跳转。请先添加 goto 到该路径再断言，或改为断言登录后可见的文案");
            }
        }
    }

    private static boolean coversPath(String pagePath, String expected) {
        if (pagePath == null || expected == null) return false;
        String target = expected.trim();
        try {
            if (target.startsWith("http://") || target.startsWith("https://"))
                target = java.net.URI.create(target).getRawPath();
        } catch (RuntimeException ignored) { }
        if (pagePath.equals(target)) return true;
        if ("/".equals(pagePath) || "/".equals(target)) return false;
        return expected.contains(pagePath) || pagePath.contains(target);
    }

    public CaseConversation.Reply assist(long projectId, CaseConversation.Request request) {
        ProjectResponse project = activeProject(projectId);
        DomScanResponse snapshot = currentSnapshot(projectId, request.pagePath());
        snapshot = flowSnapshot(projectId, project.baseUrl(), snapshot, request.additionalPages());
        return aiClient.suggest(request.message(), snapshot, request.history());
    }

    private DomScanResponse flowSnapshot(long projectId, String baseUrl, DomScanResponse entry,
                                         List<String> additionalPages) {        targetUrlPolicy.validateRequestUrl(entry.pageUrl(), baseUrl);
        if (additionalPages == null || additionalPages.isEmpty()) return entry;
        var paths = new java.util.LinkedHashSet<String>();
        paths.add(entry.pagePath());
        paths.addAll(additionalPages);
        if (paths.size() == 1) return entry;
        var elements = new ArrayList<com.graduation.smartwebtest.dom.DomElement>();
        boolean truncated = false;
        int index = 0;
        for (String path : paths) {
            DomScanResponse page = path.equals(entry.pagePath()) ? entry : currentSnapshot(projectId, path);
            targetUrlPolicy.validateRequestUrl(page.pageUrl(), baseUrl);
            String browserPath = java.net.URI.create(page.pageUrl()).getRawPath();
            String prefix = "P" + ++index + "_";
            for (var item : page.elements()) elements.add(item.onPage(prefix + item.elementId(), browserPath));
            truncated |= page.truncated();
        }
        return new DomScanResponse(entry.pageUrl(), entry.pagePath(), entry.scannedAt(), elements,
            truncated, elements.size(), entry.blockedRequests(), List.copyOf(paths));
    }

    public CaseResponse get(long caseId) {
        CaseResponse result = repository.findById(caseId).orElseThrow(() -> new ApiException(
            HttpStatus.NOT_FOUND, "CASE_NOT_FOUND", "测试用例不存在"));
        projectService.get(Long.parseLong(result.projectId()));
        return result;
    }

    public PageResponse<CaseSummary> list(long projectId, int page, int size, String status) {
        projectService.get(projectId);
        if (page < 1 || page > 10000 || size < 1 || size > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "分页参数超出范围");
        }
        if (status != null && !List.of("DRAFT", "READY", "ARCHIVED").contains(status)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "用例状态不合法");
        }
        return new PageResponse<>(repository.list(projectId, status, size, (page - 1) * size),
            page, size, repository.count(projectId, status));
    }

    @Transactional
    public CaseResponse update(long caseId, CaseUpdateRequest request) {
        CaseResponse current = get(caseId);
        if (current.status().equals("ARCHIVED")) {
            throw new ApiException(HttpStatus.CONFLICT, "CASE_ARCHIVED", "已归档用例不能修改");
        }
        ProjectResponse project = activeProject(Long.parseLong(current.projectId()));
        targetUrlPolicy.validateRequestUrl(current.elementMap().pageUrl(), project.baseUrl());
        validator.validate(request.steps(), current.elementMap(), project.baseUrl());
        List<CaseTestData> testData = normalizeTestData(request.testData());
        validateTestDataReferences(request.steps(), testData);
        List<CaseDataSet> dataSets = normalizeDataSets(request.dataSets(), request.steps());
        if (repository.update(caseId, request.version(), title(request.title()),
            requirement(request.requirementText()), request.steps(), testData, dataSets) == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "CASE_VERSION_CONFLICT", "用例版本或状态已变化");
        }
        audit.record("CASE_UPDATE", "CASE", caseId, "修改用例：" + title(request.title()));
        return get(caseId);
    }

    @Transactional
    public CaseResponse approve(long caseId, ApprovalRequest request) {
        CaseResponse current = get(caseId);
        ProjectResponse project = activeProject(Long.parseLong(current.projectId()));
        targetUrlPolicy.validateRequestUrl(current.elementMap().pageUrl(), project.baseUrl());
        validator.validate(current.steps(), current.elementMap(), project.baseUrl());
        if (repository.approve(caseId, request.version()) == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "CASE_VERSION_CONFLICT", "用例版本或状态已变化");
        }
        audit.record("CASE_APPROVE", "CASE", caseId, "审核用例：" + current.title());
        return get(caseId);
    }

    @Transactional
    public CaseResponse archive(long caseId) {
        CaseResponse current = get(caseId);
        repository.archive(caseId);
        audit.record("CASE_ARCHIVE", "CASE", caseId, "归档用例：" + current.title());
        return get(caseId);
    }

    @Transactional
    public CaseDeleteResult delete(long caseId) {
        CaseResponse current = get(caseId);
        if (repository.activeRuns(caseId) > 0)
            throw new ApiException(HttpStatus.CONFLICT, "CASE_RUNNING", "用例正在执行，请等待任务结束后再删除");
        if (repository.softDelete(caseId) == 0)
            throw new ApiException(HttpStatus.CONFLICT, "CASE_DELETE_CONFLICT", "用例已被删除或状态已变化");
        audit.record("CASE_DELETE", "CASE", caseId, "删除用例：" + current.title());
        return new CaseDeleteResult(1, 0);
    }

    @Transactional
    public CaseDeleteResult deleteBatch(long projectId, BatchDeleteRequest request) {
        projectService.get(projectId);
        List<Long> requested = request == null || request.caseIds() == null ? List.of()
            : request.caseIds().stream().filter(java.util.Objects::nonNull).distinct().toList();
        if (requested.isEmpty() || requested.size() > 50)
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "请选择 1 到 50 条用例");
        List<Long> existing = repository.findIds(projectId, requested);
        int deleted = repository.softDelete(projectId, existing);
        int skipped = requested.size() - deleted;
        audit.record("CASE_DELETE_BATCH", "PROJECT", projectId,
            "批量删除用例：" + deleted + " 条完成，" + skipped + " 条跳过（正在执行或不存在）" +
                (existing.isEmpty() ? "" : "，编号 " + existing));
        return new CaseDeleteResult(deleted, skipped);
    }

    private ProjectResponse activeProject(long projectId) {
        ProjectResponse project = projectService.get(projectId);
        if (!project.status().equals("ACTIVE")) {
            throw new ApiException(HttpStatus.CONFLICT, "PROJECT_ARCHIVED", "项目已归档");
        }
        return project;
    }

    private DomScanResponse currentSnapshot(long projectId, String pagePath) {
        DomScanResponse snapshot = domScanService.getSnapshot(projectId, pagePath);
        if (!snapshot.pagePath().equals(pagePath)) {
            throw new ApiException(HttpStatus.CONFLICT, "DOM_SNAPSHOT_MISMATCH", "请先扫描该页面");
        }
        return snapshot;
    }

    private static String title(String value) {
        String normalized = value.trim();
        if (normalized.isEmpty() || normalized.length() > 150) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "用例标题不合法");
        }
        return normalized;
    }

    private static String requirement(String value) {
        String normalized = value.trim();
        if (normalized.isEmpty() || normalized.length() > 2000) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "测试需求不合法");
        }
        return normalized;
    }

    private static void validateCoverage(CaseCoverage coverage) {
        if (coverage == null) return;
        checkCoverage(coverage.caseType(), CASE_TYPES, "caseType");
        checkCoverage(coverage.technique(), TECHNIQUES, "technique");
        checkCoverage(coverage.priority(), PRIORITIES, "priority");
        if (coverage.tags() != null) {
            if (coverage.tags().size() > 10) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "覆盖标签最多 10 个");
            }
            for (String tag : coverage.tags()) {
                if (tag == null || tag.isBlank() || tag.length() > 40) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "覆盖标签不合法");
                }
            }
        }
    }

    private static void checkCoverage(String value, Set<String> allowed, String field) {
        if (value == null || value.isBlank()) return;
        if (!allowed.contains(value.trim().toUpperCase(Locale.ROOT))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", field + " 不在允许范围内");
        }
    }

    private static CaseCoverage normalizeCoverage(CaseCoverage coverage) {
        if (coverage == null) return null;
        String caseType = upper(coverage.caseType());
        String technique = upper(coverage.technique());
        String priority = upper(coverage.priority());
        List<String> tags = coverage.tags() == null ? List.of() : coverage.tags().stream()
            .filter(tag -> tag != null && !tag.isBlank())
            .map(String::trim).distinct().limit(10).toList();
        if (caseType == null && technique == null && priority == null && tags.isEmpty()) return null;
        return new CaseCoverage(caseType, technique, priority, tags);
    }

    private static String upper(String value) {
        return value == null || value.isBlank() ? null : value.trim().toUpperCase(Locale.ROOT);
    }

    /** null 表示“保持原值”（更新场景），空列表表示“清空”。 */
    private static List<CaseTestData> normalizeTestData(List<CaseTestData> input) {
        if (input == null) return null;
        if (input.size() > 30) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "测试数据最多 30 条");
        }
        Map<String, CaseTestData> byRef = new LinkedHashMap<>();
        for (CaseTestData item : input) {
            if (item == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "测试数据不能为空对象");
            }
            String ref = item.ref() == null ? "" : item.ref().trim();
            if (!ref.matches("(RUN_INPUT_|TEST_SECRET_)[A-Z0-9_]{1,48}")) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "测试数据引用格式不合法：" + ref);
            }
            if (byRef.containsKey(ref)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "测试数据引用重复：" + ref);
            }
            String value = item.value();
            if (value != null && value.length() > 500) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "测试数据值过长：" + ref);
            }
            byRef.put(ref, new CaseTestData(ref, text(item.label(), 120, "测试数据标签"),
                value, item.sensitive(), text(item.description(), 300, "测试数据说明")));
        }
        return List.copyOf(byRef.values());
    }

    private static void validateTestDataReferences(List<TestStep> steps, List<CaseTestData> testData) {
        if (testData == null || testData.isEmpty()) return;
        Set<String> used = usedRefs(steps);
        for (CaseTestData item : testData) {
            if (!used.contains(item.ref())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "测试数据引用未在步骤中使用：" + item.ref());
            }
        }
    }

    private static Set<String> usedRefs(List<TestStep> steps) {
        Set<String> used = new java.util.HashSet<>();
        for (TestStep step : steps) {
            for (var field : List.of(step.params(), step.expected())) {
                if (field.has("secretRef")) used.add(field.path("secretRef").asText());
            }
        }
        return used;
    }

    /** null 表示“保持原值”（更新场景），空列表表示“清空”。 */
    private static List<CaseDataSet> normalizeDataSets(List<CaseDataSet> input, List<TestStep> steps) {
        if (input == null) return null;
        if (input.size() > 20) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "数据行最多 20 组");
        }
        Set<String> used = usedRefs(steps);
        List<CaseDataSet> result = new ArrayList<>();
        int index = 0;
        for (CaseDataSet item : input) {
            index++;
            if (item == null || item.values() == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "数据行内容不能为空");
            }
            if (item.values().size() > 30) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "单行数据最多 30 个变量");
            }
            Map<String, String> values = new LinkedHashMap<>();
            for (Map.Entry<String, String> entry : item.values().entrySet()) {
                String ref = entry.getKey() == null ? "" : entry.getKey().trim();
                if (!ref.matches("(RUN_INPUT_|TEST_SECRET_)[A-Z0-9_]{1,48}")) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "数据行变量名不合法：" + ref);
                }
                if (!used.contains(ref)) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "数据行变量未在步骤中使用：" + ref);
                }
                String value = entry.getValue();
                if (value != null && value.length() > 500) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "数据行值过长：" + ref);
                }
                values.put(ref, value == null ? "" : value);
            }
            String name = text(item.name(), 120, "数据行名称");
            result.add(new CaseDataSet(name == null ? "数据行 " + index : name, values));
        }
        return List.copyOf(result);
    }

    private static String text(String value, int max, String field) {
        if (value == null) return null;
        String trimmed = value.trim();
        if (trimmed.isEmpty()) return null;
        if (trimmed.length() > max) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", field + "过长");
        }
        return trimmed;
    }
}
