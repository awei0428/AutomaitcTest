package com.graduation.smartwebtest.execution;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/run-batches")
public class RunBatchController {
    private final RunBatchService service;

    public RunBatchController(RunBatchService service) {
        this.service = service;
    }

    @PostMapping
    public RunBatchService.BatchView start(@PathVariable long projectId,
                                           @RequestBody(required = false) RunBatchService.BatchRequest request) {
        return service.start(projectId, request);
    }

    @GetMapping("/{group}")
    public RunBatchService.BatchView get(@PathVariable long projectId, @PathVariable String group) {
        return service.get(projectId, group);
    }
}
