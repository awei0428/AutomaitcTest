package com.graduation.smartwebtest.casework;

import com.graduation.smartwebtest.dom.DomScanResponse;
import java.time.Instant;
import java.util.List;

public record CaseResponse(
    String id,
    String projectId,
    String title,
    String requirementText,
    String pagePath,
    DomScanResponse elementMap,
    List<TestStep> steps,
    CaseCoverage coverage,
    List<CaseTestData> testData,
    List<CaseDataSet> dataSets,
    String source,
    String status,
    int version,
    Instant createdAt,
    Instant updatedAt
) {
    public CaseSummary summary() {
        return new CaseSummary(id, projectId, title, pagePath, coverage, source, status, version, updatedAt);
    }
}
