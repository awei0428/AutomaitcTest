package com.graduation.smartwebtest.execution;

import com.graduation.smartwebtest.project.PageResponse;
import java.net.URI;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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
    public RunController(RunService service) { this.service = service; }

    @PostMapping("/cases/{caseId}/runs")
    public ResponseEntity<RunResponse> start(@PathVariable long caseId) {
        RunResponse created = service.start(caseId);
        return ResponseEntity.accepted().location(URI.create("/api/v1/runs/" + created.id()))
            .body(created);
    }

    @GetMapping("/runs/{runId}")
    public RunResponse get(@PathVariable long runId) { return service.get(runId); }

    @GetMapping("/projects/{projectId}/runs")
    public PageResponse<RunResponse> list(@PathVariable long projectId,
        @RequestParam(defaultValue = "1") int page,
        @RequestParam(defaultValue = "20") int size) {
        return service.list(projectId, page, size);
    }

    @GetMapping("/runs/{runId}/report")
    public ReportResponse report(@PathVariable long runId) { return service.report(runId); }

    @GetMapping(value = "/runs/{runId}/screenshots/{name}", produces = MediaType.IMAGE_PNG_VALUE)
    public byte[] screenshot(@PathVariable long runId, @PathVariable String name) {
        return service.screenshot(runId, name);
    }
}
