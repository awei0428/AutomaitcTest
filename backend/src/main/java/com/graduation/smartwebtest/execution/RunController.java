package com.graduation.smartwebtest.execution;

import com.graduation.smartwebtest.audit.AuditService;
import com.graduation.smartwebtest.project.PageResponse;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class RunController {
    private final RunService service;
    private final ReportAnalysisService analysis;
    private final ReportExporter exporter;
    private final AuditService audit;
    public RunController(RunService service, ReportAnalysisService analysis, ReportExporter exporter,
                         AuditService audit) {
        this.service = service;
        this.analysis = analysis;
        this.exporter = exporter;
        this.audit = audit;
    }

    public record ExportRequest(String editedTitle, String editedAnalysis) {}
    public record StartRequest(Integer version, Map<String, String> inputs, boolean visibleBrowser,
                               Boolean keepBrowserOpenOnFailure) {}

    @PostMapping("/cases/{caseId}/runs")
    public ResponseEntity<RunResponse> start(@PathVariable long caseId,
        @RequestBody(required = false) StartRequest request) {
        boolean visible = request != null && request.visibleBrowser();
        boolean keepOpen = request == null || request.keepBrowserOpenOnFailure() == null
            || request.keepBrowserOpenOnFailure();
        RunResponse created = service.start(caseId, request == null ? null : request.version(),
            request == null ? null : request.inputs(), visible, keepOpen);
        return ResponseEntity.accepted().location(URI.create("/api/v1/runs/" + created.id()))
            .body(created);
    }

    @PostMapping("/cases/{caseId}/runs/batch")
    public ResponseEntity<List<RunResponse>> startBatch(@PathVariable long caseId,
        @RequestBody(required = false) StartRequest request) {
        boolean visible = request != null && request.visibleBrowser();
        boolean keepOpen = request == null || request.keepBrowserOpenOnFailure() == null
            || request.keepBrowserOpenOnFailure();
        List<RunResponse> created = service.startBatch(caseId,
            request == null ? null : request.version(), visible, keepOpen);
        return ResponseEntity.accepted().body(created);
    }

    @GetMapping("/runs/{runId}")
    public RunResponse get(@PathVariable long runId) { return service.get(runId); }

    @GetMapping("/runs/{runId}/progress")
    public RunService.Progress progress(@PathVariable long runId) { return service.progress(runId); }

    @GetMapping("/runs/{runId}/variables")
    public Map<String, String> variables(@PathVariable long runId) { return service.variables(runId); }

    @PostMapping("/runs/{runId}/stop")
    public RunService.Progress stop(@PathVariable long runId) { return service.requestStop(runId); }

    @GetMapping("/projects/{projectId}/runs")
    public PageResponse<RunResponse> list(@PathVariable long projectId,
        @RequestParam(defaultValue = "1") int page,
        @RequestParam(defaultValue = "20") int size) {
        return service.list(projectId, page, size);
    }

    @GetMapping("/runs/{runId}/report")
    public ReportResponse report(@PathVariable long runId) { return service.report(runId); }

    @PostMapping("/runs/{runId}/report/ai-analysis")
    public ReportResponse analyze(@PathVariable long runId) {
        service.report(runId);
        ReportResponse report = analysis.regenerate(runId);
        audit.record("REPORT_ANALYZE", "RUN", runId, "重新生成 AI 报告分析");
        return report;
    }

    @PostMapping("/runs/{runId}/report/export")
    public ResponseEntity<byte[]> export(@PathVariable long runId,
        @RequestParam String format, @RequestBody(required = false) ExportRequest request) {
        byte[] file = exporter.export(service.report(runId), format,
            request == null ? null : request.editedTitle(),
            request == null ? null : request.editedAnalysis());
        audit.record("REPORT_EXPORT", "RUN", runId, "导出执行报告，格式 " + format);
        String contentType = switch (format) {
            case "md" -> "text/markdown; charset=UTF-8";
            case "mdzip" -> "application/zip";
            case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case "pdf" -> "application/pdf";
            default -> "application/octet-stream";
        };
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,
            "attachment; filename=webtest-report-" + runId + "." + (format.equals("mdzip") ? "zip" : format))
            .header(HttpHeaders.CONTENT_TYPE, contentType).body(file);
    }

    @GetMapping(value = "/runs/{runId}/screenshots/{name}", produces = MediaType.IMAGE_PNG_VALUE)
    public byte[] screenshot(@PathVariable long runId, @PathVariable String name) {
        return service.screenshot(runId, name);
    }
}
