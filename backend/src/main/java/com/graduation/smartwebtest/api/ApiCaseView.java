package com.graduation.smartwebtest.api;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record ApiCaseView(
    String id,
    String projectId,
    String name,
    String description,
    String method,
    String path,
    Map<String, String> headers,
    Map<String, String> query,
    String body,
    List<ApiAssertion> assertions,
    List<ApiVariable> variables,
    ApiCleanup cleanup,
    String status,
    Instant createdAt,
    Instant updatedAt
) {}
