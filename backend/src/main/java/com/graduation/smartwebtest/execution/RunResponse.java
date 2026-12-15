package com.graduation.smartwebtest.execution;

import java.time.Instant;

public record RunResponse(String id, String projectId, String caseId, int caseVersion,
                          String status, int passedCount, int failedCount, String failureReason,
                          Instant createdAt, Instant startedAt, Instant finishedAt,
                          boolean visibleBrowser, int totalSteps, String runGroup, String dataSetName) {}
