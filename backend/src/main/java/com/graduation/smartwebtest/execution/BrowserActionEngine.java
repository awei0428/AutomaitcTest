package com.graduation.smartwebtest.execution;

import com.fasterxml.jackson.databind.JsonNode;
import com.graduation.smartwebtest.casework.TestStep;
import com.graduation.smartwebtest.dom.DomElement;
import com.graduation.smartwebtest.dom.DomScanResponse;
import com.graduation.smartwebtest.dom.LocatorCandidate;
import com.graduation.smartwebtest.security.TargetUrlPolicy;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.WaitForSelectorState;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
public class BrowserActionEngine {
    private static final int NAVIGATION_TIMEOUT_MS = 15_000;
    public static class TestAssertionError extends AssertionError {
        private final String expected;
        private final String actual;
        public TestAssertionError(String message, String expected, String actual) {
            super(message);
            this.expected = expected;
            this.actual = actual;
        }
        public String expected() { return expected; }
        public String actual() { return actual; }
    }
    private final TargetUrlPolicy urlPolicy;

    public BrowserActionEngine(TargetUrlPolicy urlPolicy) { this.urlPolicy = urlPolicy; }

    public void execute(Page page, TestStep step, DomScanResponse snapshot, String baseUrl, Map<String, String> inputs) {
        Map<String, DomElement> elements = snapshot.elements().stream()
            .collect(Collectors.toMap(DomElement::elementId, Function.identity()));
        DomElement element = elements.get(step.targetElementId());
        Locator target = step.targetElementId() == null ? null : locate(page,
            element, "waitForVisible".equals(step.action()) || "assertVisible".equals(step.action()));
        JsonNode params = step.params();
        switch (step.action()) {
            case "goto" -> page.navigate(urlPolicy.validatePagePath(baseUrl, params.get("path").asText()),
                new Page.NavigateOptions().setTimeout(NAVIGATION_TIMEOUT_MS));
            case "click" -> {
                if ("submit".equalsIgnoreCase(element.type())) {
                    target.click(new Locator.ClickOptions().setTimeout(NAVIGATION_TIMEOUT_MS));
                } else {
                    target.click();
                }
            }
            case "fill" -> target.fill(value(params, inputs));
            case "clear" -> target.clear();
            case "selectOption" -> target.selectOption(params.get("value").asText());
            case "check" -> target.check();
            case "uncheck" -> target.uncheck();
            case "assertText" -> assertText(page, target, params.get("value").asText(),
                params.get("match").asText());
            case "assertVisible" -> target.waitFor(new Locator.WaitForOptions()
                .setState(WaitForSelectorState.VISIBLE).setTimeout(5000));
            case "assertUrlContains" -> assertUrl(page, params.get("value").asText());
            case "waitForVisible" -> {
                target.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.VISIBLE)
                    .setTimeout(params.has("timeoutMs") ? params.get("timeoutMs").asInt() : 5000));
                locate(page, elements.get(step.targetElementId()));
            }
            default -> throw new IllegalStateException("不支持的测试动作");
        }
        assertExpected(page, target, step.expected(), elements, inputs);
        urlPolicy.validateRequestUrl(page.url(), baseUrl);
    }

    private Locator locate(Page page, DomElement element) { return locate(page, element, false); }

    private Locator locate(Page page, DomElement element, boolean allowAbsent) {
        if (element == null) throw new IllegalStateException("快照元素不存在");
        if (element.pagePath() != null && !element.pagePath().equals(java.net.URI.create(page.url()).getRawPath()))
            throw new IllegalStateException("当前页面与元素所属页面不符：" + element.pagePath());
        for (LocatorCandidate candidate : element.locatorCandidates()) {
            if (!Boolean.TRUE.equals(candidate.verifiedUnique())) continue;
            try {
                Locator locator = switch (candidate.strategy()) {
                    case "testId" -> page.getByTestId(candidate.value());
                    case "role" -> page.getByRole(AriaRole.valueOf(candidate.value()
                        .toUpperCase(Locale.ROOT)), new Page.GetByRoleOptions()
                        .setName(candidate.name()).setExact(true));
                    case "label" -> page.getByLabel(candidate.value(),
                        new Page.GetByLabelOptions().setExact(true));
                    case "placeholder" -> page.getByPlaceholder(candidate.value(),
                        new Page.GetByPlaceholderOptions().setExact(true));
                    case "id" -> page.locator("[id=\"" + cssString(candidate.value()) + "\"]");
                    case "name" -> page.locator("[name=\"" + cssString(candidate.value()) + "\"]");
                    case "css" -> page.locator(candidate.value());
                    default -> null;
                };
                if (locator == null) continue;
                int count = locator.count();
                if (allowAbsent && count == 0) return locator;
                if (count == 1 && element.tagName().equalsIgnoreCase(
                    (String) locator.evaluate("el => el.tagName"))) {
                    return locator;
                }
            } catch (RuntimeException ignored) {
                // A dynamic page may invalidate one candidate; try the next verified candidate.
            }
        }
        throw new IllegalStateException("元素定位失效：" + element.elementId());
    }

    private void assertExpected(Page page, Locator target, JsonNode expected,
                                Map<String, DomElement> elements, Map<String, String> inputs) {
        String kind = expected.get("kind").asText();
        switch (kind) {
            case "none" -> { }
            case "urlContains" -> assertUrl(page, expected.get("value").asText());
            case "textVisible" -> assertText(page, null, expected.get("value").asText(), "contains");
            case "elementVisible" -> locate(page, elements.get(expected.get("elementId").asText()))
                .waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.VISIBLE).setTimeout(5000));
            case "fieldValue" -> {
                String actual = target.inputValue();
                if (!actual.equals(value(expected, inputs))) throw new TestAssertionError(
                    "输入框内容与预期不符", "输入值已隐藏", "输入值已隐藏");
            }
            case "checked" -> {
                if (!target.isChecked()) throw new TestAssertionError("复选框未勾选", "已勾选", "未勾选");
            }
            case "unchecked" -> {
                if (target.isChecked()) throw new TestAssertionError("复选框仍被勾选", "未勾选", "已勾选");
            }
            default -> throw new IllegalStateException("不支持的断言");
        }
    }

    private static void assertText(Page page, Locator scope, String value, String match) {
        if (scope != null) {
            scope.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.VISIBLE).setTimeout(5000));
            String actual = scope.innerText();
            if ("exact".equals(match) ? !actual.equals(value) : !actual.contains(value)) {
                throw new TestAssertionError("元素文本与预期不符", shortText(value), shortText(actual));
            }
            return;
        }
        Locator text = page.getByText(value, new Page.GetByTextOptions()
            .setExact("exact".equals(match))).first();
        try { text.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.VISIBLE).setTimeout(5000)); }
        catch (PlaywrightException error) { throw new TestAssertionError(
            "页面未出现预期文本", shortText(value), "5 秒内未找到可见文本"); }
    }

    private static void assertUrl(Page page, String value) {
        String expected = value == null ? "" : value.trim();
        long deadline = System.currentTimeMillis() + 5000;
        String actual = page.url();
        while (System.currentTimeMillis() < deadline) {
            actual = page.url();
            if (matchesUrl(actual, expected)) return;
            page.waitForTimeout(100);
        }
        actual = page.url();
        if (matchesUrl(actual, expected)) return;
        throw new TestAssertionError("页面 URL 与预期不符：当前地址 " + safeUrl(actual) +
            "，未包含 \"" + shortText(expected) + "\"", shortText(expected), safeUrl(actual));
    }

    private static boolean matchesUrl(String actual, String expected) {
        if (actual == null || expected == null || expected.isBlank()) return false;
        if (actual.contains(expected)) return true;
        try {
            return java.net.URLDecoder.decode(actual, java.nio.charset.StandardCharsets.UTF_8)
                .contains(expected);
        } catch (RuntimeException error) {
            return false;
        }
    }

    private static String value(JsonNode node, Map<String, String> inputs) {
        if (node.has("value")) return node.get("value").asText();
        String name = node.get("secretRef").asText();
        String secret = inputs.get(name);
        if (secret == null) throw new IllegalStateException("测试凭证未配置：" + name);
        return secret;
    }

    private static String cssString(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String shortText(String value) {
        return value == null ? "" : value.length() > 180 ? value.substring(0, 180) + "…" : value;
    }

    private static String safeUrl(String raw) {
        try {
            var uri = java.net.URI.create(raw);
            return shortText(uri.getScheme() + "://" + uri.getAuthority() + uri.getRawPath());
        } catch (RuntimeException error) { return "当前地址不可读取"; }
    }
}
