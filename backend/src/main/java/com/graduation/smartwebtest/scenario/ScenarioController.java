package com.graduation.smartwebtest.scenario;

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
public class ScenarioController {
    private final ScenarioService scenarios;
    private final ScenarioRunService runs;

    public ScenarioController(ScenarioService scenarios, ScenarioRunService runs) {
        this.scenarios = scenarios;
        this.runs = runs;
    }

    @GetMapping("/projects/{projectId}/scenarios")
    public List<ScenarioService.ScenarioView> list(@PathVariable long projectId) {
        return scenarios.list(projectId);
    }

    @PostMapping("/projects/{projectId}/scenarios")
    public ResponseEntity<ScenarioService.ScenarioView> create(@PathVariable long projectId,
                                                               @RequestBody ScenarioService.ScenarioRequest request) {
        ScenarioService.ScenarioView created = scenarios.create(projectId, request);
        return ResponseEntity.created(URI.create("/api/v1/scenarios/" + created.id())).body(created);
    }

    @GetMapping("/scenarios/{scenarioId}")
    public ScenarioService.ScenarioView get(@PathVariable long scenarioId) {
        return scenarios.get(scenarioId);
    }

    @PutMapping("/scenarios/{scenarioId}")
    public ScenarioService.ScenarioView update(@PathVariable long scenarioId,
                                               @RequestBody ScenarioService.ScenarioRequest request) {
        return scenarios.update(scenarioId, request);
    }

    @DeleteMapping("/scenarios/{scenarioId}")
    public ScenarioService.ScenarioView archive(@PathVariable long scenarioId) {
        return scenarios.archive(scenarioId);
    }

    @PostMapping("/scenarios/{scenarioId}/runs")
    public ResponseEntity<ScenarioRunService.RunView> start(@PathVariable long scenarioId) {
        ScenarioRunService.RunView created = runs.start(scenarioId);
        return ResponseEntity.accepted()
            .location(URI.create("/api/v1/scenario-runs/" + created.id())).body(created);
    }

    @GetMapping("/scenario-runs/{runId}/progress")
    public ScenarioRunService.Progress progress(@PathVariable long runId) {
        return runs.progress(runId);
    }

    @GetMapping("/scenario-runs/{runId}/report")
    public ScenarioRunService.Progress report(@PathVariable long runId) {
        return runs.progress(runId);
    }

    @PostMapping("/scenario-runs/{runId}/stop")
    public ScenarioRunService.Progress stop(@PathVariable long runId) {
        return runs.requestStop(runId);
    }
}
