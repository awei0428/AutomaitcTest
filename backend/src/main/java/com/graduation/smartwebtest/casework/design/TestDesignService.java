package com.graduation.smartwebtest.casework.design;

import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.audit.AuditService;
import com.graduation.smartwebtest.casework.CaseRequest;
import com.graduation.smartwebtest.casework.CaseResponse;
import com.graduation.smartwebtest.casework.CaseService;
import com.graduation.smartwebtest.casework.CaseSummary;
import com.graduation.smartwebtest.dom.DomScanService;
import com.graduation.smartwebtest.dom.DomScanResponse;
import com.graduation.smartwebtest.project.ProjectService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** 测试设计引擎：生成边界值/等价类/两两组合用例，并提供项目覆盖率与缺口。 */
@Service
public class TestDesignService {
    public static final Set<String> TECHNIQUES = Set.of("BOUNDARY", "EQUIVALENCE", "PAIRWISE");
    public static final List<String> CASE_TYPES = List.of("FUNCTIONAL", "NEGATIVE", "BOUNDARY",
        "FLOW", "SECURITY", "ACCESSIBILITY", "COMPATIBILITY", "USABILITY");
    private static final Map<String, String> TYPE_LABELS = Map.of(
        "FUNCTIONAL", "功能正向", "NEGATIVE", "负向/异常", "BOUNDARY", "边界",
        "FLOW", "多页流程", "SECURITY", "安全", "ACCESSIBILITY", "无障碍",
        "COMPATIBILITY", "兼容性", "USABILITY", "可用性");

    private final TestDesignPlanner planner = new TestDesignPlanner();
    private final ProjectService projects;
    private final DomScanService scans;
    private final CaseService cases;
    private final AuditService audit;

    public TestDesignService(ProjectService projects, DomScanService scans, CaseService cases, AuditService audit) {
        this.projects = projects;
        this.scans = scans;
        this.cases = cases;
        this.audit = audit;
    }

    public record Dimension(String caseType, String label, int total, Map<String, Integer> techniques,
                            List<String> pages) {}
    public record Gap(String caseType, String label, String reason) {}
    public record Coverage(int totalCases, List<Dimension> dimensions, List<Gap> gaps,
                           List<String> techniques) {}

    public List<CaseRequest> preview(long projectId, String pagePath, List<String> techniques, Integer maxCases) {
        projects.get(projectId);
        DomScanResponse snapshot = scans.getSnapshot(projectId, pagePath);
        if (!snapshot.pagePath().equals(pagePath)) {
            throw new ApiException(HttpStatus.CONFLICT, "DOM_SNAPSHOT_MISMATCH", "请先扫描该页面");
        }
        return planner.plan(snapshot, normalizeTechniques(techniques), maxCases);
    }

    public List<CaseSummary> generate(long projectId, String pagePath, List<String> techniques, Integer maxCases) {
        List<CaseRequest> requests = preview(projectId, pagePath, techniques, maxCases);
        List<CaseSummary> created = new ArrayList<>();
        for (CaseRequest request : requests) {
            CaseResponse response = cases.createGenerated(projectId, request);
            created.add(response.summary());
        }
        audit.record("CASE_DESIGN_GENERATE", "PROJECT", projectId,
            "规则生成 " + created.size() + " 条用例（" + String.join("/", normalizeTechniques(techniques)) + "）");
        return created;
    }

    public Coverage coverage(long projectId) {
        projects.get(projectId);
        List<CaseSummary> all = cases.list(projectId, 1, 100, null).items();
        Map<String, Dimension> byType = new LinkedHashMap<>();
        Map<String, java.util.Set<String>> pages = new LinkedHashMap<>();
        Map<String, Map<String, Integer>> techniques = new LinkedHashMap<>();
        for (String type : CASE_TYPES) {
            pages.put(type, new java.util.LinkedHashSet<>());
            techniques.put(type, new LinkedHashMap<>());
        }
        int total = 0;
        for (CaseSummary summary : all) {
            if (summary.coverage() == null || summary.coverage().caseType() == null) continue;
            String type = summary.coverage().caseType();
            if (!CASE_TYPES.contains(type)) continue;
            total++;
            pages.get(type).add(summary.pagePath());
            if (summary.coverage().technique() != null) {
                techniques.get(type).merge(summary.coverage().technique(), 1, Integer::sum);
            }
        }
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (CaseSummary summary : all) {
            if (summary.coverage() != null && summary.coverage().caseType() != null) {
                counts.merge(summary.coverage().caseType(), 1, Integer::sum);
            }
        }
        List<Dimension> dimensions = new ArrayList<>();
        List<Gap> gaps = new ArrayList<>();
        for (String type : CASE_TYPES) {
            int count = counts.getOrDefault(type, 0);
            dimensions.add(new Dimension(type, TYPE_LABELS.get(type), count,
                techniques.get(type), List.copyOf(pages.get(type))));
            if (count == 0) {
                gaps.add(new Gap(type, TYPE_LABELS.get(type), "当前项目还没有该类型的用例"));
            }
        }
        return new Coverage(all.size(), dimensions, gaps, List.copyOf(TECHNIQUES));
    }

    private static List<String> normalizeTechniques(List<String> techniques) {
        List<String> result = new ArrayList<>();
        if (techniques == null || techniques.isEmpty()) {
            return List.of("BOUNDARY", "EQUIVALENCE", "PAIRWISE");
        }
        for (String technique : techniques) {
            String value = technique == null ? "" : technique.trim().toUpperCase(Locale.ROOT);
            if (!TECHNIQUES.contains(value)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "不支持的测试设计方法：" + technique);
            }
            if (!result.contains(value)) result.add(value);
        }
        return result;
    }
}
