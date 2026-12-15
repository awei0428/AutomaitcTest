package com.graduation.smartwebtest.casework.design;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.graduation.smartwebtest.casework.CaseCoverage;
import com.graduation.smartwebtest.casework.CaseRequest;
import com.graduation.smartwebtest.casework.CaseTestData;
import com.graduation.smartwebtest.casework.TestStep;
import com.graduation.smartwebtest.dom.DomElement;
import com.graduation.smartwebtest.dom.DomScanResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 规则化测试设计：从页面快照的表单字段与约束生成边界值、等价类和两两组合用例。
 * 只生成“可验证的 UI 行为”：非法值提交后表单仍可见；合法值校验输入框回填。
 */
public class TestDesignPlanner {
    private static final int DEFAULT_MAX_CASES = 30;
    private static final Set<String> SKIP_TYPES = Set.of("hidden", "checkbox", "radio", "submit",
        "button", "reset", "file", "image", "range", "color", "date", "time", "datetime-local", "month", "week");

    private record Field(DomElement element, String ref, String label, String type, boolean sensitive) {}
    private record ValueSpec(String value, String basis, boolean valid) {}

    public List<CaseRequest> plan(DomScanResponse snapshot, List<String> techniques, Integer maxCases) {
        if (snapshot == null || snapshot.elements() == null) return List.of();
        int limit = maxCases == null ? DEFAULT_MAX_CASES : Math.max(1, Math.min(30, maxCases));
        Set<String> wanted = new LinkedHashSet<>();
        if (techniques != null) {
            for (String technique : techniques) {
                if (technique != null) wanted.add(technique.trim().toUpperCase(Locale.ROOT));
            }
        }
        if (wanted.isEmpty()) wanted.addAll(List.of("BOUNDARY", "EQUIVALENCE", "PAIRWISE"));

        List<Field> fields = fields(snapshot, uniqueElement(snapshot, element -> isSubmit(element)));
        if (fields.isEmpty()) return List.of();
        DomElement submit = uniqueElement(snapshot, element -> isSubmit(element));
        DomElement anchor = submit != null ? submit : uniqueElement(snapshot, element -> "form".equals(element.tagName()));
        if (anchor == null) anchor = fields.get(0).element();

        List<CaseRequest> cases = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        Map<String, List<ValueSpec>> boundary = new LinkedHashMap<>();
        for (Field field : fields) boundary.put(field.ref(), boundaryValues(field));

        if (wanted.contains("BOUNDARY")) {
            for (Field field : fields) {
                for (ValueSpec spec : boundary.get(field.ref())) {
                    if (cases.size() >= limit) break;
                    addCase(cases, seen, missingCase(snapshot, field, spec, "BOUNDARY",
                        "边界值", submit, anchor));
                }
            }
        }
        if (wanted.contains("EQUIVALENCE")) {
            for (Field field : fields) {
                for (ValueSpec spec : equivalenceValues(field)) {
                    if (cases.size() >= limit) break;
                    addCase(cases, seen, missingCase(snapshot, field, spec, "EQUIVALENCE",
                        "等价类", submit, anchor));
                }
            }
        }
        if (wanted.contains("PAIRWISE") && submit != null) {
            List<PairwiseGenerator.Param> params = new ArrayList<>();
            Map<String, Field> byRef = new LinkedHashMap<>();
            for (Field field : fields) {
                List<String> invalid = boundary.get(field.ref()).stream()
                    .filter(spec -> !spec.valid()).map(ValueSpec::value).distinct().limit(2).toList();
                if (invalid.size() >= 2 && params.size() < 3) {
                    params.add(new PairwiseGenerator.Param(field.ref(), invalid));
                    byRef.put(field.ref(), field);
                }
            }
            if (params.size() >= 2) {
                List<Map<String, String>> rows = PairwiseGenerator.generate(params);
                int index = 0;
                for (Map<String, String> row : rows) {
                    if (cases.size() >= limit) break;
                    index++;
                    addCase(cases, seen, pairwiseCase(snapshot, row, byRef, index, submit, anchor));
                }
            }
        }
        return cases;
    }

    private CaseRequest missingCase(DomScanResponse snapshot, Field field, ValueSpec spec,
                                    String technique, String label, DomElement submit, DomElement anchor) {
        String title = label + "-" + field.label() + "-" + spec.basis();
        title = truncate(title, 150);
        List<TestStep> steps = new ArrayList<>();
        steps.add(gotoStep(snapshot.pagePath()));
        steps.add(fillStep(field, spec.value(), false));
        if (spec.valid()) {
            steps.set(1, fillStep(field, spec.value(), true));
        } else if (submit != null && anchor != null) {
            steps.add(clickStep(submit.elementId()));
            steps.add(assertVisibleStep(anchor.elementId()));
        }
        CaseCoverage coverage = new CaseCoverage(
            spec.valid() ? "FUNCTIONAL" : (technique.equals("BOUNDARY") ? "BOUNDARY" : "NEGATIVE"),
            technique, field.sensitive() ? "P1" : "P1", tags(snapshot.pagePath(), field, technique));
        String requirement = "验证字段「" + field.label() + "」在" + spec.basis() + "下的行为；"
            + (spec.valid() ? "输入后应保留该值。" : "非法值提交后页面应保持可用，不出现脚本错误。")
            + "（由规则生成：" + technique + "）";
        return new CaseRequest(title, requirement, snapshot.pagePath(), List.of(), coverage,
            List.of(testData(field, spec)), null, steps);
    }

    private CaseRequest pairwiseCase(DomScanResponse snapshot, Map<String, String> row,
                                     Map<String, Field> byRef, int index,
                                     DomElement submit, DomElement anchor) {
        List<TestStep> steps = new ArrayList<>();
        steps.add(gotoStep(snapshot.pagePath()));
        List<CaseTestData> data = new ArrayList<>();
        for (Map.Entry<String, String> entry : row.entrySet()) {
            Field field = byRef.get(entry.getKey());
            steps.add(fillStep(field, entry.getValue(), false));
            data.add(new CaseTestData(field.ref(), field.label(), entry.getValue(), field.sensitive(),
                "两两组合：非法/边界输入"));
        }
        steps.add(clickStep(submit.elementId()));
        steps.add(assertVisibleStep(anchor.elementId()));
        String title = "两两组合-" + index + "-" + snapshot.pagePath();
        CaseCoverage coverage = new CaseCoverage("NEGATIVE", "PAIRWISE", "P1",
            List.of(tagPart(snapshot.pagePath()), "pairwise", "form"));
        String requirement = "用两两组合覆盖 " + row.size() + " 个字段的非法值组合，提交后表单仍可用"
            + "（由规则生成：PAIRWISE）";
        return new CaseRequest(truncate(title, 150), requirement, snapshot.pagePath(), List.of(),
            coverage, data, null, steps);
    }

    private void addCase(List<CaseRequest> cases, Set<String> seen, CaseRequest request) {
        String key = request.title() + "|" + request.coverage().technique() + "|" +
            (request.testData() == null ? "" : request.testData().stream()
                .map(item -> item.ref() + "=" + item.value()).reduce("", (a, b) -> a + ";" + b));
        if (seen.add(key)) cases.add(request);
    }

    private List<Field> fields(DomScanResponse snapshot, DomElement submit) {
        List<Field> fields = new ArrayList<>();
        Set<String> usedRefs = new LinkedHashSet<>();
        List<DomElement> elements = snapshot.elements();
        int submitIndex = submit == null ? -1 : elements.indexOf(submit);
        int formIndex = -1;
        if (submitIndex >= 0) {
            for (int i = submitIndex - 1; i >= 0; i--) {
                if ("form".equals(elements.get(i).tagName())) { formIndex = i; break; }
            }
        }
        int start = formIndex >= 0 ? formIndex + 1 : 0;
        int end = submitIndex >= 0 ? submitIndex : elements.size();
        List<DomElement> candidates = new ArrayList<>();
        for (int i = start; i < end; i++) candidates.add(elements.get(i));
        if (candidates.stream().noneMatch(TestDesignPlanner::isField)) candidates = elements;

        int index = 0;
        for (DomElement element : candidates) {
            if (!isField(element) || !hasUnique(element)) continue;
            index++;
            String label = firstText(element.label(), element.ariaLabel(), element.placeholder(),
                element.name(), element.id(), "字段" + index);
            String base = firstText(element.name(), element.id(), element.label(), element.type(), "FIELD")
                .toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9_]", "_");
            if (base.isBlank()) base = "FIELD";
            String ref = "RUN_INPUT_" + truncate(base, 40);
            String candidate = ref;
            int suffix = 2;
            while (!usedRefs.add(candidate)) {
                candidate = ref + "_" + suffix++;
            }
            String type = element.type() == null ? "" : element.type().toLowerCase(Locale.ROOT);
            fields.add(new Field(element, candidate, label, type, "password".equals(type)));
        }
        return fields;
    }

    private List<ValueSpec> boundaryValues(Field field) {
        List<ValueSpec> values = new ArrayList<>();
        DomElement element = field.element();
        boolean required = Boolean.TRUE.equals(element.required());
        if (required) values.add(new ValueSpec("", "必填为空", false));
        values.add(new ValueSpec("   ", "纯空格", false));
        Integer min = element.minLength();
        Integer max = element.maxLength();
        if (min != null && min > 1) {
            values.add(new ValueSpec("a".repeat(min - 1), "长度 minLength-1", false));
            values.add(new ValueSpec("a".repeat(min), "长度 minLength", true));
        }
        if (max != null) {
            if (max > 1) values.add(new ValueSpec("a".repeat(max - 1), "长度 maxLength-1", true));
            values.add(new ValueSpec("a".repeat(max), "长度 maxLength", true));
            values.add(new ValueSpec("a".repeat(Math.min(500, max + 1)), "长度 maxLength+1", false));
            values.add(new ValueSpec("a".repeat(Math.min(1000, max + 20)), "长度 maxLength+20", false));
        }
        if ("email".equals(field.type())) {
            values.add(new ValueSpec("plainaddress", "邮箱缺少 @", false));
            values.add(new ValueSpec("a@", "邮箱缺少域名", false));
            values.add(new ValueSpec("@b.com", "邮箱缺少用户名", false));
            values.add(new ValueSpec("demo@example.com", "合法邮箱", true));
        } else if ("number".equals(field.type())) {
            values.add(new ValueSpec("abc", "非数字", false));
            values.add(new ValueSpec("-1", "负数", false));
            values.add(new ValueSpec("0", "零", true));
        } else if ("password".equals(field.type())) {
            values.add(new ValueSpec("Aa1", "密码过短", false));
            if (min == null || min < 10) values.add(new ValueSpec("Aa1!aaaaaa", "密码 10 位", true));
            if (max == null) values.add(new ValueSpec("Aa1!" + "a".repeat(126), "密码 130 位", false));
        } else if (values.isEmpty()) {
            values.add(new ValueSpec("测试文本", "合法文本", true));
        }
        return values.stream().limit(8).toList();
    }

    private List<ValueSpec> equivalenceValues(Field field) {
        List<ValueSpec> values = new ArrayList<>();
        if (Boolean.TRUE.equals(field.element().required())) {
            values.add(new ValueSpec("", "必填类：空", false));
        }
        values.add(new ValueSpec("   ", "空白类", false));
        if ("email".equals(field.type())) {
            values.add(new ValueSpec("not-an-email", "非法格式类", false));
            values.add(new ValueSpec("user@example.com", "合法格式类", true));
        } else if ("number".equals(field.type())) {
            values.add(new ValueSpec("12x", "非数字类", false));
            values.add(new ValueSpec("10", "数字类", true));
        } else if ("password".equals(field.type())) {
            values.add(new ValueSpec("short", "过短类", false));
            values.add(new ValueSpec("ValidPass-123", "合法密码类", true));
        } else {
            values.add(new ValueSpec("A".repeat(1000), "超长类", false));
            values.add(new ValueSpec("等价类文本", "合法文本类", true));
        }
        return values;
    }

    private TestStep gotoStep(String pagePath) {
        ObjectNode params = JsonNodeFactory.instance.objectNode().put("path", pagePath);
        ObjectNode expected = JsonNodeFactory.instance.objectNode().put("kind", "none");
        return new TestStep("goto", null, params, expected);
    }

    private TestStep fillStep(Field field, String value, boolean assertValue) {
        ObjectNode params = JsonNodeFactory.instance.objectNode().put("secretRef", field.ref());
        ObjectNode expected = JsonNodeFactory.instance.objectNode()
            .put("kind", assertValue ? "fieldValue" : "none");
        if (assertValue) expected.put("secretRef", field.ref());
        return new TestStep("fill", field.element().elementId(), params, expected);
    }

    private TestStep clickStep(String elementId) {
        return new TestStep("click", elementId, JsonNodeFactory.instance.objectNode(),
            JsonNodeFactory.instance.objectNode().put("kind", "none"));
    }

    private TestStep assertVisibleStep(String elementId) {
        ObjectNode expected = JsonNodeFactory.instance.objectNode()
            .put("kind", "elementVisible").put("elementId", elementId);
        return new TestStep("assertVisible", elementId, JsonNodeFactory.instance.objectNode(), expected);
    }

    private CaseTestData testData(Field field, ValueSpec spec) {
        return new CaseTestData(field.ref(), field.label(), spec.value(), field.sensitive(), spec.basis());
    }

    private List<String> tags(String pagePath, Field field, String technique) {
        return List.of(tagPart(pagePath), technique.toLowerCase(Locale.ROOT),
            "field", tagPart(field.type().isEmpty() ? "text" : field.type()));
    }

    private static String tagPart(String value) {
        if (value == null || value.isBlank()) return "page";
        String tag = value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "-");
        tag = tag.replaceAll("-+", "-").replaceAll("^-|-$", "");
        return tag.isBlank() ? "page" : truncate(tag, 40);
    }

    private static DomElement uniqueElement(DomScanResponse snapshot, java.util.function.Predicate<DomElement> filter) {
        for (DomElement element : snapshot.elements()) {
            if (filter.test(element) && hasUnique(element)) return element;
        }
        return null;
    }

    private static boolean hasUnique(DomElement element) {
        return element.locatorCandidates() != null && element.locatorCandidates().stream()
            .anyMatch(candidate -> Boolean.TRUE.equals(candidate.verifiedUnique()));
    }

    private static boolean isField(DomElement element) {
        String tag = element.tagName() == null ? "" : element.tagName().toLowerCase(Locale.ROOT);
        String type = element.type() == null ? "" : element.type().toLowerCase(Locale.ROOT);
        if ("textarea".equals(tag)) return true;
        return "input".equals(tag) && !SKIP_TYPES.contains(type);
    }

    private static boolean isSubmit(DomElement element) {
        String tag = element.tagName() == null ? "" : element.tagName().toLowerCase(Locale.ROOT);
        String type = element.type() == null ? "" : element.type().toLowerCase(Locale.ROOT);
        return "button".equals(tag) && "submit".equals(type)
            || "input".equals(tag) && "submit".equals(type);
    }

    private static String firstText(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) return value.trim();
        }
        return "";
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
