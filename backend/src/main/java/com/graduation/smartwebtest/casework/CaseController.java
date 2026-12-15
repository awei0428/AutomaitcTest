package com.graduation.smartwebtest.casework;

import com.graduation.smartwebtest.project.PageResponse;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class CaseController {
    private final CaseService service;

    public CaseController(CaseService service) {
        this.service = service;
    }

    @PostMapping("/projects/{projectId}/cases")
    public ResponseEntity<CaseResponse> createManual(@PathVariable long projectId,
                                                      @Valid @RequestBody CaseRequest request) {
        CaseResponse created = service.createManual(projectId, request);
        return ResponseEntity.created(URI.create("/api/v1/cases/" + created.id())).body(created);
    }

    @PostMapping("/projects/{projectId}/cases/generate")
    public ResponseEntity<GeneratedCasesResponse> generate(@PathVariable long projectId,
        @Valid @RequestBody CaseGenerateRequest request) {
        return ResponseEntity.status(201).body(service.generate(projectId, request));
    }

    @PostMapping("/projects/{projectId}/cases/assistant")
    public CaseConversation.Reply assistant(@PathVariable long projectId,
        @Valid @RequestBody CaseConversation.Request request) {
        return service.assist(projectId, request);
    }

    @GetMapping("/projects/{projectId}/cases")
    public PageResponse<CaseSummary> list(@PathVariable long projectId,
        @RequestParam(defaultValue = "1") int page,
        @RequestParam(defaultValue = "20") int size,
        @RequestParam(required = false) String status) {
        return service.list(projectId, page, size, status);
    }

    @GetMapping("/cases/{caseId}")
    public CaseResponse get(@PathVariable long caseId) {
        return service.get(caseId);
    }

    @PutMapping("/cases/{caseId}")
    public CaseResponse update(@PathVariable long caseId, @Valid @RequestBody CaseUpdateRequest request) {
        return service.update(caseId, request);
    }

    @PostMapping("/cases/{caseId}/approve")
    public CaseResponse approve(@PathVariable long caseId, @Valid @RequestBody ApprovalRequest request) {
        return service.approve(caseId, request);
    }

    @DeleteMapping("/cases/{caseId}")
    public CaseService.CaseDeleteResult delete(@PathVariable long caseId) {
        return service.delete(caseId);
    }

    @PostMapping("/projects/{projectId}/cases/delete")
    public CaseService.CaseDeleteResult deleteBatch(@PathVariable long projectId,
        @RequestBody CaseService.BatchDeleteRequest request) {
        return service.deleteBatch(projectId, request);
    }
}
