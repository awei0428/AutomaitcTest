package com.graduation.smartwebtest.project;

import java.time.Instant;

public record ProjectResponse(
    String id,
    String name,
    String description,
    String baseUrl,
    String status,
    boolean hidden,
    String domPagePath,
    Instant domScannedAt,
    Instant createdAt,
    Instant updatedAt
) {}
