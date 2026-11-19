package com.graduation.smartwebtest.settings;

import com.graduation.smartwebtest.casework.OpenAiCompatibleClient;
import com.graduation.smartwebtest.auth.AuthContext;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/settings")
public class SettingsController {
    private final SettingsService settings;
    private final OpenAiCompatibleClient ai;
    public SettingsController(SettingsService settings, OpenAiCompatibleClient ai) {
        this.settings = settings;
        this.ai = ai;
    }
    @GetMapping
    public SettingsService.SettingsView get() { return settings.view(); }
    @PutMapping
    public SettingsService.SettingsView update(@RequestBody SettingsService.SettingsUpdate input) {
        AuthContext.admin();
        return settings.update(input);
    }

    @PostMapping("/verify-ai")
    public Map<String, Object> verifyAi() {
        AuthContext.admin();
        ai.complete("仅输出 JSON 对象 {\"ok\":true}，用于测试模型接口连通性。",
            "请返回连接测试 JSON。", null);
        return Map.of("connected", true, "model", settings.config().model());
    }
}
