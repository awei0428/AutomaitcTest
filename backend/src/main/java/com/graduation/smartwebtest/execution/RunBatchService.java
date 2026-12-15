package com.graduation.smartwebtest.execution;

import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.audit.AuditService;
import com.graduation.smartwebtest.casework.CaseService;
import com.graduation.smartwebtest.casework.CaseSummary;
import com.graduation.smartwebtest.project.ProjectService;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** 风险分层批量执行：冒烟（P0/冒烟标签）与回归（P0+P1）。 */
@Service
public class RunBatchService {
    public static final List<String> SCOPES = List.of("SMOKE", "REGRESSION", "ALL");
    private static final int MAX_CASES = 30;

    private final CaseService cases;
    private final RunService runs;
    private final RunRepository repository;
    private final ProjectService projects;
    private final AuditService audit;

    public RunBatchService(CaseService cases, RunService runs, RunRepository repository,
                           ProjectService projects, AuditService audit) {
        this.cases = cases;
        this.runs = runs;
        this.repository = repository;
        this.projects = projects;
        this.audit = audit;
    }

    public record BatchRequest(String scope, String tag, String caseType, String priority) {}
    public record BatchView(String group, String scope, int total, int passed, int failed,
                            int running, List<RunResponse> runs) {}

    public BatchView start(long projectId, BatchRequest request) {
        projects.get(projectId);
        String scope = request == null || request.scope() == null ? "SMOKE"
            : request.scope().trim().toUpperCase(Locale.ROOT);
        if (!SCOPES.contains(scope)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "不支持的批量范围：" + scope);
        }
        String tag = request == null || request.tag() == null ? null : request.tag().trim().toLowerCase(Locale.ROOT);
        String caseType = request == null || request.caseType() == null ? null
            : request.caseType().trim().toUpperCase(Locale.ROOT);
        String priority = request == null || request.priority() == null ? null
            : request.priority().trim().toUpperCase(Locale.ROOT);
        List<CaseSummary> selected = new ArrayList<>();
        for (CaseSummary item : cases.list(projectId, 1, 100, null).items()) {
            if (!"READY".equals(item.status()) || item.coverage() == null) continue;
            String itemPriority = item.coverage().priority();
            List<String> tags = item.coverage().tags() == null ? List.of() : item.coverage().tags();
            boolean scopeMatch = switch (scope) {
                case "SMOKE" -> "P0".equals(itemPriority) || tags.stream()
                    .anyMatch(value -> "smoke".equalsIgnoreCase(value));
                case "REGRESSION" -> "P0".equals(itemPriority) || "P1".equals(itemPriority);
                default -> true;
            };
            if (!scopeMatch) continue;
            if (priority != null && !priority.equals(itemPriority)) continue;
            if (caseType != null && !caseType.equals(item.coverage().caseType())) continue;
            if (tag != null && tags.stream().noneMatch(value -> value.equalsIgnoreCase(tag))) continue;
            selected.add(item);
            if (selected.size() >= MAX_CASES) break;
        }
        if (selected.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "NO_CASES_FOR_BATCH",
                "没有符合 " + scope + " 范围的已审核用例");
        }
        String group = UUID.randomUUID().toString();
        List<RunResponse> started = new ArrayList<>();
        for (CaseSummary item : selected) {
            started.add(runs.startInGroup(Long.parseLong(item.id()), item.version(), java.util.Map.of(),
                false, true, group, scope + " 批量"));
        }
        audit.record("RUN_BATCH_START", "PROJECT", projectId,
            "启动 " + scope + " 批量：" + started.size() + " 条（group=" + group + "）");
        return view(group, scope, started);
    }

    public BatchView get(long projectId, String group) {
        projects.get(projectId);
        List<RunResponse> runs = repository.listByGroup(group);
        if (runs.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "BATCH_NOT_FOUND", "批量执行不存在");
        }
        if (!String.valueOf(projectId).equals(runs.get(0).projectId())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "BATCH_NOT_FOUND", "批量执行不存在");
        }
        return view(group, "BATCH", runs);
    }

    private BatchView view(String group, String scope, List<RunResponse> runs) {
        int passed = (int) runs.stream().filter(run -> "PASSED".equals(run.status())).count();
        int failed = (int) runs.stream().filter(run -> "FAILED".equals(run.status())).count();
        int running = (int) runs.stream().filter(run -> "RUNNING".equals(run.status())
            || "QUEUED".equals(run.status())).count();
        return new BatchView(group, scope, runs.size(), passed, failed, running, runs);
    }
}
