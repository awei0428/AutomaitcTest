package com.graduation.smartwebtest.skill;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.graduation.smartwebtest.api.ApiException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** 内置测试规则 Skill：MCP 读取为上下文，平台提供 zip 下载。 */
@Service
public class SkillService {
    public static final String SKILL_NAME = "webtest-test-design";
    private static final String VERSION = "1.3.0";
    private static final String DESCRIPTION =
        "Web 测试覆盖规则与用例设计方法：功能/负向/边界/流程/安全/无障碍，含 MCP 用例契约";
    private static final List<String> REFERENCES =
        List.of("coverage-matrix.md", "case-design.md", "security-accessibility.md");

    private final ObjectMapper json;

    public SkillService(ObjectMapper json) {
        this.json = json;
    }

    public record SkillInfo(String name, String version, String description, String downloadUrl) {}

    public List<SkillInfo> list() {
        return List.of(new SkillInfo(SKILL_NAME, VERSION, DESCRIPTION,
            "/api/v1/skills/" + SKILL_NAME + ".zip"));
    }

    /** 返回 SKILL.md、参考文档和示例，供 MCP Agent 作为生成用例的上下文。 */
    public Map<String, Object> load(String name) {
        if (!SKILL_NAME.equals(name)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "SKILL_NOT_FOUND", "Skill 不存在：" + name);
        }
        Map<String, String> references = new LinkedHashMap<>();
        for (String file : REFERENCES) {
            references.put(file, readText("skills/" + SKILL_NAME + "/references/" + file));
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("name", SKILL_NAME);
        payload.put("version", VERSION);
        payload.put("description", DESCRIPTION);
        payload.put("guide", readText("skills/" + SKILL_NAME + "/SKILL.md"));
        payload.put("references", references);
        payload.put("examples", readText("skills/" + SKILL_NAME + "/examples/cases.json"));
        payload.put("usage", "先按 guide 的工作流探索页面；按 references 选择覆盖维度；"
            + "生成用例时填写 coverage；先 validate_case，再 import_case。");
        return payload;
    }

    public byte[] zip() {
        try (InputStream input = new ClassPathResource("skills/" + SKILL_NAME + ".zip").getInputStream()) {
            return input.readAllBytes();
        } catch (IOException error) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SKILL_PACKAGE_MISSING",
                "Skill 压缩包尚未打包，请运行 scripts/build-test-skill.ps1");
        }
    }

    private String readText(String path) {
        try (InputStream input = new ClassPathResource(path).getInputStream()) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "SKILL_UNREADABLE",
                "Skill 文件读取失败：" + path);
        }
    }
}
