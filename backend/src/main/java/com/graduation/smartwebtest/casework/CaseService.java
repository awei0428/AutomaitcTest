package com.graduation.smartwebtest.casework;

import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.dom.DomScanResponse;
import com.graduation.smartwebtest.dom.DomScanService;
import com.graduation.smartwebtest.project.PageResponse;
import com.graduation.smartwebtest.project.ProjectResponse;
import com.graduation.smartwebtest.project.ProjectService;
import com.graduation.smartwebtest.security.TargetUrlPolicy;
import com.graduation.smartwebtest.settings.SettingsService;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class CaseService {
    private final CaseRepository repository;
    private final ProjectService projectService;
    private final DomScanService domScanService;
    private final CaseStepValidator validator;
    private final CaseGenerationParser parser;
    private final OpenAiCompatibleClient aiClient;
    private final TargetUrlPolicy targetUrlPolicy;
    private final TransactionTemplate transactions;
    private final SettingsService settings;

    public CaseService(CaseRepository repository, ProjectService projectService, DomScanService domScanService,
                       CaseStepValidator validator, CaseGenerationParser parser,
                       OpenAiCompatibleClient aiClient, TargetUrlPolicy targetUrlPolicy,
                       TransactionTemplate transactions, SettingsService settings) {
        this.repository = repository;
        this.projectService = projectService;
        this.domScanService = domScanService;
        this.validator = validator;
        this.parser = parser;
        this.aiClient = aiClient;
        this.targetUrlPolicy = targetUrlPolicy;
        this.transactions = transactions;
        this.settings = settings;
    }

    @Transactional
    public CaseResponse createManual(long projectId, CaseRequest request) {
        return createDraft(projectId, request, "MANUAL");
    }

    @Transactional
    public CaseResponse importFromAgent(long projectId, CaseRequest request) {
        return createDraft(projectId, request, "MCP");
    }

    private CaseResponse createDraft(long projectId, CaseRequest request, String source) {
        ProjectResponse project = activeProject(projectId);
        DomScanResponse snapshot = currentSnapshot(projectId, request.pagePath());
        validator.validate(request.steps(), snapshot, project.baseUrl());
        long id = repository.create(projectId, title(request.title()), requirement(request.requirementText()),
            request.pagePath(), snapshot, request.steps(), source);
        return get(id);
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
                long id = repository.create(projectId, title(draft.title()), requirement,
                    draft.pagePath(), caseSnapshot, draft.steps(), "AI");
                result.add(get(id).summary());
            }
            return result;
        });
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
                    "SECRET_REFERENCE_UNCONFIRMED", "AI_RESPONSE_INVALID").contains(error.code())) throw error;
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
            for (TestStep step : draft.steps()) {
                String reference = step.params().path("secretRef").asText();
                if (reference.startsWith("TEST_SECRET_") && !approvedRefs.contains(reference))
                    throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "SECRET_REFERENCE_UNCONFIRMED",
                        "模型生成了未经指定的密码引用。请在对话中明确提供 TEST_SECRET_ 变量名后重试");
            }
        }
    }

    public CaseConversation.Reply assist(long projectId, CaseConversation.Request request) {
        ProjectResponse project = activeProject(projectId);
        DomScanResponse snapshot = currentSnapshot(projectId, request.pagePath());
        snapshot = flowSnapshot(projectId, project.baseUrl(), snapshot, request.additionalPages());
        return aiClient.suggest(request.message(), snapshot, request.history());
    }

    private DomScanResponse flowSnapshot(long projectId, String baseUrl, DomScanResponse entry,
                                         List<String> additionalPages) {
        targetUrlPolicy.validateRequestUrl(entry.pageUrl(), baseUrl);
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
        if (repository.update(caseId, request.version(), title(request.title()),
            requirement(request.requirementText()), request.steps()) == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "CASE_VERSION_CONFLICT", "用例版本或状态已变化");
        }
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
        return get(caseId);
    }

    @Transactional
    public CaseResponse archive(long caseId) {
        get(caseId);
        repository.archive(caseId);
        return get(caseId);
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
}
