package com.graduation.smartwebtest.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.graduation.smartwebtest.api.ApiException;
import org.junit.jupiter.api.Test;

class TargetUrlPolicyTest {
    private final TargetUrlPolicy policy = new TargetUrlPolicy("http://localhost:8088");

    @Test
    void acceptsOnlyConfiguredLocalOriginAndSimplePagePath() {
        assertEquals("http://localhost:8088", policy.validateBaseUrl("http://localhost:8088"));
        assertEquals("http://localhost:8088/login",
            policy.validatePagePath("http://localhost:8088", "/login"));
        policy.validateRequestUrl("http://localhost:8088/login", "http://localhost:8088");
    }

    @Test
    void rejectsMetadataAndOtherLocalServices() {
        assertThrows(ApiException.class, () -> policy.validateBaseUrl("http://169.254.169.254"));
        assertThrows(ApiException.class, () -> policy.validateBaseUrl("http://localhost:3306"));
        assertThrows(ApiException.class, () -> policy.validateRequestUrl(
            "http://127.0.0.1:8088/login", "http://localhost:8088"));
        assertThrows(ApiException.class, () -> policy.validateRequestUrl(
            "http://localhost:8088@169.254.169.254/latest/meta-data", "http://localhost:8088"));
    }

    @Test
    void rejectsPathEscapeAndEmbeddedUrlParts() {
        for (String path : new String[] {"//evil.com", "/../login", "/%2e%2e/login",
            "/login?next=http://evil.com", "https://evil.com/login", "/a\\b"}) {
            assertThrows(ApiException.class,
                () -> policy.validatePagePath("http://localhost:8088", path), path);
        }
    }
}
