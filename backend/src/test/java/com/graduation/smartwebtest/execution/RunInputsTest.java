package com.graduation.smartwebtest.execution;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.casework.CaseResponse;
import com.graduation.smartwebtest.casework.CaseTestData;
import com.graduation.smartwebtest.casework.TestStep;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RunInputsTest {
    private static TestStep fill(String ref) {
        var params = JsonNodeFactory.instance.objectNode().put("secretRef", ref);
        return new TestStep("fill", "E001", params, JsonNodeFactory.instance.objectNode().put("kind", "none"));
    }

    private static CaseResponse testCase(List<CaseTestData> testData) {
        return new CaseResponse("1", "1", "登录", "需求", "/login", null,
            List.of(fill("RUN_INPUT_EMAIL"), fill("RUN_INPUT_PASSWORD")), null, testData, null,
            "MCP", "DRAFT", 1, Instant.now(), Instant.now());
    }

    @Test
    void generatedTestDataIsUsedAndOverriddenBySuppliedValues() {
        var testData = List.of(
            new CaseTestData("RUN_INPUT_EMAIL", "邮箱", "demo@example.com", false, "等价类：合法邮箱"),
            new CaseTestData("RUN_INPUT_PASSWORD", "密码", "generated-pass", true, "边界值"));
        Map<String, String> merged = RunService.resolveInputs(testCase(testData),
            Map.of("RUN_INPUT_PASSWORD", "override-pass"));
        assertEquals("demo@example.com", merged.get("RUN_INPUT_EMAIL"));
        assertEquals("override-pass", merged.get("RUN_INPUT_PASSWORD"));
    }

    @Test
    void blankGeneratedValueStillRequiresManualInput() {
        var testData = List.of(
            new CaseTestData("RUN_INPUT_EMAIL", "邮箱", "", false, "需人工填写"),
            new CaseTestData("RUN_INPUT_PASSWORD", "密码", "generated-pass", true, ""));
        ApiException error = assertThrows(ApiException.class,
            () -> RunService.resolveInputs(testCase(testData), Map.of()));
        assertEquals("RUN_INPUT_REQUIRED", error.code());
    }

    @Test
    void rejectsUndeclaredSuppliedInput() {
        var testData = List.of(
            new CaseTestData("RUN_INPUT_EMAIL", "邮箱", "a@b.com", false, ""),
            new CaseTestData("RUN_INPUT_PASSWORD", "密码", "pass", true, ""));
        ApiException error = assertThrows(ApiException.class,
            () -> RunService.resolveInputs(testCase(testData), Map.of("RUN_INPUT_OTHER", "x")));
        assertEquals("RUN_INPUT_UNKNOWN", error.code());
    }
}
