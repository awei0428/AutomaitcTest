package com.graduation.smartwebtest.project;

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
@RequestMapping("/api/v1/projects")
public class ProjectController {
    private final ProjectService service;

    public ProjectController(ProjectService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<ProjectResponse> create(@Valid @RequestBody ProjectRequest request) {
        ProjectResponse created = service.create(request);
        return ResponseEntity.created(URI.create("/api/v1/projects/" + created.id())).body(created);
    }

    @GetMapping
    public PageResponse<ProjectResponse> list(
        @RequestParam(defaultValue = "1") int page,
        @RequestParam(defaultValue = "20") int size,
        @RequestParam(required = false) String status,
        @RequestParam(defaultValue = "false") boolean includeHidden
    ) {
        return service.list(page, size, status, includeHidden);
    }

    @GetMapping("/{projectId}")
    public ProjectResponse get(@PathVariable long projectId) {
        return service.get(projectId);
    }

    @PutMapping("/{projectId}")
    public ProjectResponse update(@PathVariable long projectId, @Valid @RequestBody ProjectRequest request) {
        return service.update(projectId, request);
    }

    @DeleteMapping("/{projectId}")
    public ResponseEntity<Void> delete(@PathVariable long projectId) {
        service.delete(projectId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{projectId}/archive")
    public ProjectResponse archive(@PathVariable long projectId) {
        return service.archive(projectId);
    }

    @PostMapping("/{projectId}/restore")
    public ProjectResponse restore(@PathVariable long projectId) {
        return service.restore(projectId);
    }

    public record VisibilityRequest(boolean hidden) {}

    @PutMapping("/{projectId}/visibility")
    public ProjectResponse visibility(@PathVariable long projectId, @RequestBody VisibilityRequest request) {
        return service.setHidden(projectId, request.hidden());
    }
}
