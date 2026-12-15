package com.graduation.smartwebtest.api;

import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class ApiTestController {
    private final ApiCaseService cases;
    private final ApiRunService runs;

    public ApiTestController(ApiCaseService cases, ApiRunService runs) {
        this.cases = cases;
        this.runs = runs;
    }

    @GetMapping("/projects/{projectId}/api-cases")
    public List<ApiCaseView> list(@PathVariable long projectId) {
        return cases.list(projectId);
    }

    @PostMapping("/projects/{projectId}/api-cases")
    public ResponseEntity<ApiCaseView> create(@PathVariable long projectId,
                                              @RequestBody ApiCaseRequest request) {
        ApiCaseView created = cases.create(projectId, request);
        return ResponseEntity.created(URI.create("/api/v1/api-cases/" + created.id())).body(created);
    }

    @GetMapping("/api-cases/{caseId}")
    public ApiCaseView get(@PathVariable long caseId) {
        return cases.get(caseId);
    }

    @PutMapping("/api-cases/{caseId}")
    public ApiCaseView update(@PathVariable long caseId, @RequestBody ApiCaseRequest request) {
        return cases.update(caseId, request);
    }

    @DeleteMapping("/api-cases/{caseId}")
    public ApiCaseView archive(@PathVariable long caseId) {
        return cases.archive(caseId);
    }

    @PostMapping("/api-cases/{caseId}/runs")
    public ResponseEntity<ApiRunView> start(@PathVariable long caseId) {
        ApiRunView created = runs.start(caseId);
        return ResponseEntity.accepted().location(URI.create("/api/v1/api-runs/" + created.id())).body(created);
    }

    @GetMapping("/api-runs/{runId}")
    public ApiRunView getRun(@PathVariable long runId) {
        return runs.get(runId);
    }

    @GetMapping("/projects/{projectId}/api-runs")
    public List<ApiRunView> listRuns(@PathVariable long projectId) {
        return runs.list(projectId);
    }
}
