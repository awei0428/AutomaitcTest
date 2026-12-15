package com.graduation.smartwebtest.casework;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.graduation.smartwebtest.api.ApiException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class CaseGenerationParser {
    private static final Set<String> ACTIONS = Set.of("goto", "click", "fill", "clear",
        "selectOption", "check", "uncheck", "assertText", "assertVisible",
        "assertUrlContains", "waitForVisible");
    private final ObjectMapper strictJson;

    public record Draft(String title, String pagePath, List<TestStep> steps, List<CaseTestData> testData) {}

    public CaseGenerationParser(ObjectMapper json) {
        this.strictJson = json.copy().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
    }

    public List<Draft> parse(String content, int maxCases) {
        if (content == null || content.length() > 100_000) invalid("模型输出为空或过长");
        try (JsonParser reader = strictJson.getFactory().createParser(content)) {
            JsonNode root = strictJson.readTree(reader);
            if (reader.nextToken() != null) invalid("模型输出包含额外内容");
            exactFields(root, Set.of("cases"));
            JsonNode cases = root.get("cases");
            if (cases == null || !cases.isArray() || cases.isEmpty() ||
                cases.size() > 3 || cases.size() > maxCases) invalid("模型用例数量不合法");
            List<Draft> result = new ArrayList<>();
            for (JsonNode item : cases) {
                Set<String> itemFields = new HashSet<>();
                if (!item.isObject()) invalid("模型用例结构不合法");
                item.fieldNames().forEachRemaining(itemFields::add);
                if (!itemFields.containsAll(Set.of("title", "pagePath", "steps")) ||
                    !Set.of("title", "pagePath", "steps", "testData").containsAll(itemFields))
                    invalid("模型用例字段不符合 Schema");
                String title = requiredText(item, "title", 150);
                String pagePath = requiredText(item, "pagePath", 512);
                JsonNode stepsNode = item.get("steps");
                if (stepsNode == null || !stepsNode.isArray() || stepsNode.isEmpty() || stepsNode.size() > 30)
                    invalid("模型步骤数不合法");
                List<TestStep> steps = new ArrayList<>();
                for (JsonNode step : stepsNode) {
                    exactFields(step, Set.of("action", "targetElementId", "params", "expected"));
                    if (!ACTIONS.contains(requiredText(step, "action", 32))) invalid("模型动作不合法");
                    JsonNode target = step.get("targetElementId");
                    if (target == null || !(target.isNull() || target.isTextual()) ||
                        (target.isTextual() && target.textValue().length() > 16)) invalid("目标元素 ID 格式不合法");
                    if (!step.get("params").isObject() || !step.get("expected").isObject())
                        invalid("步骤参数或预期结果格式不合法");
                    removeNullFields((com.fasterxml.jackson.databind.node.ObjectNode) step.get("params"));
                    removeNullFields((com.fasterxml.jackson.databind.node.ObjectNode) step.get("expected"));
                    steps.add(strictJson.treeToValue(step, TestStep.class));
                }
                result.add(new Draft(title, pagePath, steps, parseTestData(item.get("testData"))));
            }
            return result;
        } catch (IOException | IllegalArgumentException exception) {
            invalid("模型输出不是合格的 JSON 用例");
            return List.of();
        }
    }

    private List<CaseTestData> parseTestData(JsonNode node) {
        if (node == null || node.isNull()) return List.of();
        if (!node.isArray() || node.size() > 30) invalid("模型测试数据不合法");
        List<CaseTestData> result = new ArrayList<>();
        for (JsonNode item : node) {
            if (!item.isObject()) invalid("模型测试数据项不合法");
            Set<String> fields = new HashSet<>();
            item.fieldNames().forEachRemaining(fields::add);
            if (!fields.contains("ref") || !Set.of("ref", "label", "value", "sensitive", "description")
                .containsAll(fields)) invalid("模型测试数据字段不符合 Schema");
            try {
                result.add(strictJson.treeToValue(item, CaseTestData.class));
            } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
                invalid("模型测试数据结构不合法");
            }
        }
        return result;
    }

    private static void removeNullFields(com.fasterxml.jackson.databind.node.ObjectNode object) {
        List<String> omitted = new ArrayList<>();
        object.fields().forEachRemaining(field -> {
            if (field.getValue().isNull()) omitted.add(field.getKey());
        });
        object.remove(omitted);
    }

    private static void exactFields(JsonNode node, Set<String> expected) {
        if (node == null || !node.isObject()) invalid("模型输出对象结构不合法");
        Set<String> actual = new HashSet<>();
        node.fieldNames().forEachRemaining(actual::add);
        if (!actual.equals(expected)) invalid("模型输出字段不符合 Schema");
    }

    private static String requiredText(JsonNode node, String field, int max) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.textValue().isBlank() ||
            value.textValue().length() > max) invalid("模型输出字段不合法：" + field);
        return value.textValue();
    }

    private static void invalid(String message) {
        throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_MODEL_OUTPUT", message);
    }
}
