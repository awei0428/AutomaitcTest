package com.graduation.smartwebtest.guide;

import java.time.Instant;
import java.util.List;

public record GuideView(
    String id,
    String projectId,
    String name,
    String description,
    String source,
    String status,
    List<GuideNode> nodes,
    Instant createdAt,
    Instant updatedAt
) {}
