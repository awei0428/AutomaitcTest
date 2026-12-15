package com.graduation.smartwebtest.security;

import com.graduation.smartwebtest.audit.AuditService;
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
    private final AuditService audit;
    public TargetAllowlistController(TargetUrlPolicy policy, AuditService audit) {
        this.policy = policy;
        this.audit = audit;
    }
    public record TargetRequest(String origin) {}

    @GetMapping
    public List<TargetUrlPolicy.AllowedTarget> list() { return policy.list(); }

    @PostMapping
    public TargetUrlPolicy.AllowedTarget add(@RequestBody TargetRequest request) {
        AuthContext.admin();
        TargetUrlPolicy.AllowedTarget added = policy.add(request.origin());
        audit.record("ALLOWLIST_ADD", "ORIGIN", added.origin(), "加入站点白名单：" + added.origin());
        return added;
    }

    @DeleteMapping
    public Map<String, Boolean> remove(@RequestBody TargetRequest request) {
        AuthContext.admin();
        policy.remove(request.origin());
        audit.record("ALLOWLIST_REMOVE", "ORIGIN", request.origin(), "移出站点白名单：" + request.origin());
        return Map.of("removed", true);
    }
}
