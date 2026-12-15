package com.graduation.smartwebtest.skill;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.graduation.smartwebtest.api.ApiException;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SkillServiceTest {
    private final SkillService skills = new SkillService(new ObjectMapper());

    @Test
    void loadsBundledGuideReferencesAndZip() {
        Map<String, Object> payload = skills.load(SkillService.SKILL_NAME);
        assertTrue(((String) payload.get("guide")).contains("覆盖维度"));
        assertTrue(((Map<?, ?>) payload.get("references")).containsKey("coverage-matrix.md"));
        assertTrue(skills.zip().length > 1000);
        assertTrue(skills.list().get(0).downloadUrl().endsWith(".zip"));
    }

    @Test
    void rejectsUnknownSkill() {
        assertThrows(ApiException.class, () -> skills.load("missing-skill"));
        assertFalse(skills.list().isEmpty());
    }
}
