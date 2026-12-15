package com.graduation.smartwebtest.skill;

import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 登录后可下载测试规则 Skill 包；MCP 通过 get_skill 工具读取同一份内容。 */
@RestController
@RequestMapping("/api/v1/skills")
public class SkillController {
    private final SkillService service;

    public SkillController(SkillService service) {
        this.service = service;
    }

    @GetMapping
    public List<SkillService.SkillInfo> list() {
        return service.list();
    }

    @GetMapping("/{name}.zip")
    public ResponseEntity<byte[]> download(@PathVariable String name) {
        if (!SkillService.SKILL_NAME.equals(name)) return ResponseEntity.notFound().build();
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + ".zip\"")
            .contentType(MediaType.parseMediaType("application/zip"))
            .body(service.zip());
    }
}
