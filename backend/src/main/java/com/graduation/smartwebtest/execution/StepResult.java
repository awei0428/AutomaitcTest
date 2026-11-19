package com.graduation.smartwebtest.execution;

import java.time.Instant;

public record StepResult(int stepIndex, String action, String targetElementId, String status,
                         long durationMs, String message, String screenshotUrl, Instant createdAt,
                         String pageUrl, String expectedSummary, String actualSummary,
                         String failureStage) {}
