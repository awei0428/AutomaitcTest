package com.graduation.smartwebtest.dom;

import jakarta.validation.Valid;
import com.graduation.smartwebtest.project.ProjectRepository;
import java.util.List;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/projects/{projectId}")
public class DomScanController {
    private final DomScanService service;

    public DomScanController(DomScanService service) {
        this.service = service;
    }

    @PostMapping("/dom-scans")
    public DomScanResponse scan(@PathVariable long projectId, @Valid @RequestBody DomScanRequest request) {
        return service.scan(projectId, request.pagePath());
    }

    @GetMapping("/dom-snapshot")
    public DomScanResponse snapshot(@PathVariable long projectId,
                                    @RequestParam(required = false) String pagePath) {
        return pagePath == null ? service.getSnapshot(projectId) : service.getSnapshot(projectId, pagePath);
    }

    @GetMapping("/dom-snapshots")
    public List<ProjectRepository.SnapshotSummary> snapshots(@PathVariable long projectId) {
        return service.listSnapshots(projectId);
    }
}
