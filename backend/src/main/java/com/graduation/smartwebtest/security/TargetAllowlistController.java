package com.graduation.smartwebtest.security;

import com.graduation.smartwebtest.auth.AuthContext;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/target-allowlist")
public class TargetAllowlistController {
    private final TargetUrlPolicy policy;
    public TargetAllowlistController(TargetUrlPolicy policy) { this.policy = policy; }
    public record TargetRequest(String origin) {}

    @GetMapping
    public List<TargetUrlPolicy.AllowedTarget> list() { return policy.list(); }

    @PostMapping
    public TargetUrlPolicy.AllowedTarget add(@RequestBody TargetRequest request) {
        AuthContext.admin();
        return policy.add(request.origin());
    }

    @DeleteMapping
    public Map<String, Boolean> remove(@RequestBody TargetRequest request) {
        AuthContext.admin();
        policy.remove(request.origin());
        return Map.of("removed", true);
    }
}
