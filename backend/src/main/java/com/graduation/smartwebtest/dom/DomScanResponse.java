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
    int blockedRequests,
    List<String> flowPages
) {
    public DomScanResponse(String pageUrl, String pagePath, Instant scannedAt, List<DomElement> elements,
                           boolean truncated, int totalElements, int blockedRequests) {
        this(pageUrl, pagePath, scannedAt, elements, truncated, totalElements, blockedRequests, List.of());
    }

    public DomScanResponse {
        flowPages = flowPages == null ? List.of() : List.copyOf(flowPages);
    }
}
