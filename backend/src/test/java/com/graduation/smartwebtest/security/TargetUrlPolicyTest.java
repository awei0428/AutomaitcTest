package com.graduation.smartwebtest.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.graduation.smartwebtest.api.ApiException;
import org.junit.jupiter.api.Test;

class TargetUrlPolicyTest {
    private final TargetUrlPolicy policy = new TargetUrlPolicy("http://localhost:5000");

    @Test
    void acceptsOnlyConfiguredLocalOriginAndSimplePagePath() {
        assertEquals("http://localhost:5000", policy.validateBaseUrl("http://localhost:5000"));
        assertEquals("http://localhost:5000/dynamic_controls",
            policy.validatePagePath("http://localhost:5000", "/dynamic_controls"));
        policy.validateRequestUrl("http://localhost:5000/login", "http://localhost:5000");
    }

    @Test
    void rejectsMetadataAndOtherLocalServices() {
        assertThrows(ApiException.class, () -> policy.validateBaseUrl("http://169.254.169.254"));
        assertThrows(ApiException.class, () -> policy.validateBaseUrl("http://localhost:3306"));
        assertThrows(ApiException.class, () -> policy.validateRequestUrl(
            "http://127.0.0.1:5000/login", "http://localhost:5000"));
        assertThrows(ApiException.class, () -> policy.validateRequestUrl(
            "http://localhost:5000@169.254.169.254/latest/meta-data", "http://localhost:5000"));
    }

    @Test
    void rejectsPathEscapeAndEmbeddedUrlParts() {
        for (String path : new String[] {"//evil.com", "/../login", "/%2e%2e/login",
            "/login?next=http://evil.com", "https://evil.com/login", "/a\\b"}) {
            assertThrows(ApiException.class,
                () -> policy.validatePagePath("http://localhost:5000", path), path);
        }
    }
}
