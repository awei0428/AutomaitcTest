package com.graduation.smartwebtest.casework;

import java.time.Instant;

public record CaseSummary(String id, String projectId, String title, String pagePath,
                          String source, String status, int version, Instant updatedAt) {}
