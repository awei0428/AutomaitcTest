package com.graduation.smartwebtest.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.audit.AuditService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class SettingsServiceTest {
    private final SettingsService settings = new SettingsService(mock(JdbcTemplate.class),
        new SecretCipher(""), mock(AuditService.class), "", "", "",
        "api.openai.com,localhost,127.0.0.1", "http://localhost:8088");

    @Test
    void acceptsOnlyExplicitModelHosts() {
        assertEquals("https://api.openai.com/v1/chat/completions",
            settings.endpoint("https://api.openai.com/v1").toString());
        assertThrows(ApiException.class, () -> settings.endpoint("https://169.254.169.254/v1"));
        assertThrows(ApiException.class, () -> settings.endpoint("http://api.openai.com/v1"));
        assertThrows(ApiException.class, () -> settings.endpoint("https://api.openai.com.evil.test/v1"));
    }
}
