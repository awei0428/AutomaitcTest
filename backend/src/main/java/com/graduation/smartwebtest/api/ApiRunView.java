package com.graduation.smartwebtest.api;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record ApiRunView(
    String id,
    String apiCaseId,
    String projectId,
    String caseName,
    String status,
    Integer httpStatus,
    Long durationMs,
    Map<String, String> responseHeaders,
    String responseBody,
    List<ApiAssertionResult> assertionResults,
    ApiCleanupResult cleanupResult,
    int passedCount,
    int failedCount,
    String error,
    Instant createdAt,
    Instant startedAt,
    Instant finishedAt
) {}
