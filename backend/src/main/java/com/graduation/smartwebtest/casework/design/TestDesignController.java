package com.graduation.smartwebtest.casework.design;

import com.graduation.smartwebtest.casework.CaseRequest;
import com.graduation.smartwebtest.casework.CaseSummary;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/projects/{projectId}")
public class TestDesignController {
    private final TestDesignService service;

    public TestDesignController(TestDesignService service) {
        this.service = service;
    }

    public record DesignRequest(
        @NotBlank @Size(max = 512) String pagePath,
        @Size(max = 3) List<String> techniques,
        Integer maxCases
    ) {}

    public record PreviewResponse(List<CaseRequest> cases, int count) {}
    public record GenerateResponse(List<CaseSummary> created, int count) {}

    @PostMapping("/case-designs/preview")
    public PreviewResponse preview(@PathVariable long projectId,
                                   @Valid @RequestBody DesignRequest request) {
        List<CaseRequest> cases = service.preview(projectId, request.pagePath(),
            request.techniques(), request.maxCases());
        return new PreviewResponse(cases, cases.size());
    }

    @PostMapping("/case-designs/generate")
    public GenerateResponse generate(@PathVariable long projectId,
                                     @Valid @RequestBody DesignRequest request) {
        List<CaseSummary> created = service.generate(projectId, request.pagePath(),
            request.techniques(), request.maxCases());
        return new GenerateResponse(created, created.size());
    }

    @GetMapping("/coverage")
    public TestDesignService.Coverage coverage(@PathVariable long projectId) {
        return service.coverage(projectId);
    }
}
