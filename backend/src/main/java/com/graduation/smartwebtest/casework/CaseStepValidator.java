package com.graduation.smartwebtest.casework;

import com.fasterxml.jackson.databind.JsonNode;
import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.dom.DomElement;
import com.graduation.smartwebtest.dom.DomScanResponse;
import com.graduation.smartwebtest.security.TargetUrlPolicy;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class CaseStepValidator {
    private static final Set<String> ACTIONS = Set.of("goto", "click", "fill", "clear",
        "selectOption", "check", "uncheck", "assertText", "assertVisible",
        "assertUrlContains", "waitForVisible");
    private static final Set<String> EXPECTED_KINDS = Set.of("none", "urlContains", "textVisible",
        "elementVisible", "fieldValue", "checked", "unchecked");

    private final TargetUrlPolicy targetUrlPolicy;

    public CaseStepValidator(TargetUrlPolicy targetUrlPolicy) {
        this.targetUrlPolicy = targetUrlPolicy;
    }

    public void validate(List<TestStep> steps, DomScanResponse snapshot, String baseUrl) {
        if (steps == null || steps.isEmpty() || steps.size() > 30) fail("步骤数必须在 1 到 30 之间");
        Map<String, DomElement> elements = new HashMap<>();
        for (DomElement element : snapshot.elements()) elements.put(element.elementId(), element);
        boolean hasAssertion = false;
        for (int i = 0; i < steps.size(); i++) {
            TestStep step = steps.get(i);
            if (step == null || !ACTIONS.contains(step.action()) || step.params() == null ||
                !step.params().isObject() || step.expected() == null || !step.expected().isObject()) {
                fail("第 " + (i + 1) + " 步结构或动作不合法");
            }
            String action = step.action();
            JsonNode params = step.params();
            JsonNode expected = step.expected();
            String kind = text(expected, "kind", 32);
            if (!EXPECTED_KINDS.contains(kind)) fail("预期结果类型不合法");
            keys(expected, Set.of("kind", "value", "elementId", "secretRef"));
            DomElement target = step.targetElementId() == null ? null : elements.get(step.targetElementId());
            if (step.targetElementId() != null && target == null) fail("目标元素 ID 不在当前快照中");
            if (target != null && target.locatorCandidates().stream()
                .noneMatch(candidate -> Boolean.TRUE.equals(candidate.verifiedUnique()))) {
                fail("目标元素没有已验证的唯一定位方式");
            }

            switch (action) {
                case "goto" -> {
                    noTarget(step);
                    keys(params, Set.of("path"));
                    String path = text(params, "path", 512);
                    targetUrlPolicy.validatePagePath(baseUrl, path);
                    if (!snapshot.flowPages().isEmpty() && !snapshot.flowPages().contains(path))
                        fail("跳转目标不在本用例选定的页面内");
                    expectOneOf(kind, "none", "urlContains");
                }
                case "click" -> {
                    requireTarget(target);
                    if (!isClickable(target)) fail("第 " + (i + 1) + " 步的目标 " + target.elementId() +
                        " 不支持 click，请从支持 click 的元素中选择");
                    keys(params, Set.of());
                    expectOneOf(kind, "none", "textVisible", "urlContains", "elementVisible");
                }
                case "fill" -> {
                    requireTextField(target);
                    keys(params, Set.of("value", "secretRef"));
                    boolean hasValue = params.has("value");
                    boolean hasRef = params.has("secretRef");
                    if (hasValue == hasRef) fail("fill 必须且只能提供 value 或 secretRef");
                    if (hasValue) string(params, "value", 500, true);
                    if (hasRef) secretRef(params, "secretRef");
                    if ("password".equalsIgnoreCase(target.type()) && !hasRef) {
                        fail("密码字段必须使用运行时数据引用或已有密钥引用");
                    }
                    expectOneOf(kind, "none", "fieldValue");
                    if (kind.equals("fieldValue")) {
                        if (hasValue && !string(params, "value", 500, true).equals(string(expected, "value", 500, true)))
                            fail("输入值与预期值不一致");
                        if (hasRef && !secretRef(params, "secretRef").equals(secretRef(expected, "secretRef")))
                            fail("输入密钥引用与预期不一致");
                    }
                }
                case "clear" -> {
                    requireTextField(target);
                    keys(params, Set.of());
                    expectOneOf(kind, "none", "fieldValue");
                    if (kind.equals("fieldValue") && !string(expected, "value", 500, true).isEmpty())
                        fail("clear 的预期值必须为空字符串");
                }
                case "selectOption" -> {
                    requireTarget(target);
                    if (!target.tagName().equals("select")) fail("目标元素不是下拉框");
                    keys(params, Set.of("value"));
                    String value = text(params, "value", 80);
                    if (target.options().stream().noneMatch(option -> value.equals(option.value())))
                        fail("下拉选项不在 DOM 快照中");
                    expectOneOf(kind, "none", "fieldValue");
                    if (kind.equals("fieldValue") && !value.equals(text(expected, "value", 80)))
                        fail("选项值与预期值不一致");
                }
                case "check", "uncheck" -> {
                    requireTarget(target);
                    if (!"checkbox".equals(target.role()))
                        fail("第 " + (i + 1) + " 步的目标 " + target.elementId() +
                            " 不是复选框，请从支持 check 或 uncheck 的元素中选择");
                    keys(params, Set.of());
                    if (!kind.equals(action.equals("check") ? "checked" : "unchecked"))
                        fail("勾选动作缺少对应断言");
                }
                case "assertText" -> {
                    keys(params, Set.of("value", "match"));
                    String value = text(params, "value", 500);
                    expectOneOf(kind, "textVisible");
                    if (!value.equals(text(expected, "value", 500))) fail("文本断言值不一致");
                    expectOneOf(text(params, "match", 16), "contains", "exact");
                }
                case "assertVisible" -> {
                    requireTarget(target);
                    keys(params, Set.of());
                    expectElement(kind, expected, target.elementId());
                }
                case "assertUrlContains" -> {
                    noTarget(step);
                    keys(params, Set.of("value"));
                    String value = text(params, "value", 512);
                    expectOneOf(kind, "urlContains");
                    if (!value.equals(text(expected, "value", 512))) fail("URL 断言值不一致");
                }
                case "waitForVisible" -> {
                    requireTarget(target);
                    keys(params, Set.of("timeoutMs"));
                    if (params.has("timeoutMs")) {
                        JsonNode timeout = params.get("timeoutMs");
                        if (!timeout.isIntegralNumber() || timeout.asInt() < 100 || timeout.asInt() > 15000)
                            fail("等待时间必须在 100 到 15000 毫秒之间");
                    }
                    expectElement(kind, expected, target.elementId());
                }
                default -> fail("不支持的动作");
            }
            validateExpectedFields(kind, expected, elements);
            if (!kind.equals("none")) hasAssertion = true;
        }
        if (!hasAssertion) fail("用例至少需要一个可验证的断言");
    }

    static boolean isClickable(DomElement element) {
        return element.tagName().equals("button") || element.tagName().equals("a") ||
            "button".equals(element.role());
    }

    private static void validateExpectedFields(String kind, JsonNode expected, Map<String, DomElement> elements) {
        Set<String> allowed = switch (kind) {
            case "none", "checked", "unchecked" -> Set.of("kind");
            case "urlContains", "textVisible" -> Set.of("kind", "value");
            case "elementVisible" -> Set.of("kind", "elementId");
            case "fieldValue" -> Set.of("kind", "value", "secretRef");
            default -> Set.of();
        };
        keys(expected, allowed);
        switch (kind) {
            case "urlContains", "textVisible" -> text(expected, "value", 512);
            case "elementVisible" -> {
                String id = text(expected, "elementId", 16);
                if (!elements.containsKey(id)) fail("预期元素 ID 不在快照中");
            }
            case "fieldValue" -> {
                if (expected.has("value") == expected.has("secretRef"))
                    fail("fieldValue 必须提供 value 或 secretRef");
                if (expected.has("value")) string(expected, "value", 500, true);
                if (expected.has("secretRef")) secretRef(expected, "secretRef");
            }
            default -> {}
        }
    }

    private static void expectElement(String kind, JsonNode expected, String targetId) {
        expectOneOf(kind, "elementVisible");
        if (!targetId.equals(text(expected, "elementId", 16))) fail("预期元素与目标不一致");
    }

    private static void requireTextField(DomElement target) {
        requireTarget(target);
        if (!(target.tagName().equals("input") || target.tagName().equals("textarea")) ||
            Set.of("checkbox", "radio", "button", "submit", "reset", "file")
                .contains(target.type() == null ? "" : target.type().toLowerCase())) {
            fail("目标元素不支持文本输入");
        }
    }

    private static void requireTarget(DomElement target) {
        if (target == null) fail("动作必须指定快照中的元素 ID");
    }

    private static void noTarget(TestStep step) {
        if (step.targetElementId() != null) fail("页面级动作不得指定元素 ID");
    }

    private static void keys(JsonNode object, Set<String> allowed) {
        if (!object.isObject()) fail("步骤参数必须是对象");
        Set<String> fields = new HashSet<>();
        object.fieldNames().forEachRemaining(fields::add);
        if (!allowed.containsAll(fields)) fail("步骤包含未允许的字段");
    }

    private static String text(JsonNode object, String field, int max) {
        String value = string(object, field, max, false);
        if (value.isBlank()) fail(field + " 不能为空");
        return value;
    }

    private static String string(JsonNode object, String field, int max, boolean allowEmpty) {
        JsonNode node = object.get(field);
        if (node == null || !node.isTextual() || node.textValue().length() > max ||
            (!allowEmpty && node.textValue().isBlank())) fail(field + " 不合法");
        return node.textValue();
    }

    private static String secretRef(JsonNode object, String field) {
        String value = text(object, field, 64);
        if (!value.matches("(TEST_SECRET_|RUN_INPUT_)[A-Z0-9_]{1,48}"))
            fail("测试数据引用格式不合法");
        return value;
    }

    private static void expectOneOf(String value, String... allowed) {
        for (String item : allowed) if (item.equals(value)) return;
        fail("动作与预期结果不匹配");
    }

    private static void fail(String message) {
        throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_TEST_CASE", message);
    }
}
