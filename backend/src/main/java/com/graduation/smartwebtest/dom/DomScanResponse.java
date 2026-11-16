package com.graduation.smartwebtest.dom;

import java.time.Instant;
import java.util.List;

public record DomScanResponse(
    String pageUrl,
    String pagePath,
    Instant scannedAt,
    List<DomElement> elements,
    boolean truncated,
    int totalElements,
    int blockedRequests
) {}
