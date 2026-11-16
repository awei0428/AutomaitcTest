package com.graduation.smartwebtest.project;

import java.time.Instant;

public record ProjectResponse(
    String id,
    String name,
    String description,
    String baseUrl,
    String status,
    String domPagePath,
    Instant domScannedAt,
    Instant createdAt,
    Instant updatedAt
) {}
