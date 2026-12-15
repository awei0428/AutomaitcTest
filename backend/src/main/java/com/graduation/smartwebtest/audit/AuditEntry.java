package com.graduation.smartwebtest.audit;

import java.time.Instant;

public record AuditEntry(String id, String userId, String username, String action,
                         String targetType, String targetId, String summary,
                         String ip, String userAgent, Instant createdAt) {}
