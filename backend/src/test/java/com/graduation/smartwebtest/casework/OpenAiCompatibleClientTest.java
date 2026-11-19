package com.graduation.smartwebtest.casework;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.dom.DomScanResponse;
import com.graduation.smartwebtest.settings.SettingsService;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OpenAiCompatibleClientTest {
    private final ObjectMapper json = new ObjectMapper();
    private final DomScanResponse snapshot = new DomScanResponse(
        "http://localhost:5000/login", "/login", Instant.now(), List.of(), false, 0, 0);

    @Test
    void sendsSchemaAndCompactDomToCompatibleEndpoint() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> body = new AtomicReference<>();
        server.createContext("/v1/chat/completions", exchange -> {
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] reply = "{\"choices\":[{\"message\":{\"content\":\"{\\\"cases\\\":[]}\"}}]}"
                .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, reply.length);
            exchange.getResponseBody().write(reply);
            exchange.close();
        });
        server.start();
        try {
            SettingsService settings = mock(SettingsService.class);
            String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            when(settings.config()).thenReturn(new SettingsService.AiConfig(base, "test-model",
                "test-only-key", false, true, 1, "测试报告"));
            when(settings.endpoint(base)).thenReturn(URI.create(base + "/chat/completions"));
            OpenAiCompatibleClient client = new OpenAiCompatibleClient(json, settings);
            assertEquals("{\"cases\":[]}", client.generate("登录失败提示", snapshot, 1, null, null));
            assertTrue(body.get().contains("generated-cases") || body.get().contains("Generated test cases"));
            assertTrue(body.get().contains("/login"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void reportsMissingConfigurationWithoutGeneratingCases() throws Exception {
        SettingsService settings = mock(SettingsService.class);
        when(settings.config()).thenReturn(new SettingsService.AiConfig("", "", "",
            false, true, 1, "测试报告"));
        OpenAiCompatibleClient client = new OpenAiCompatibleClient(json, settings);
        assertThrows(ApiException.class, () -> client.generate("登录失败提示", snapshot, 1, null, null));
    }
}
