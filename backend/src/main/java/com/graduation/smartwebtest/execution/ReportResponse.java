package com.graduation.smartwebtest.execution;

import java.time.Instant;
import java.util.List;

public record ReportResponse(RunResponse run, String summary, Instant generatedAt,
                             List<StepResult> steps, String aiAnalysis, String analysisStatus,
                             String projectName, String caseTitle, String pagePath,
                             String targetUrl) {}
