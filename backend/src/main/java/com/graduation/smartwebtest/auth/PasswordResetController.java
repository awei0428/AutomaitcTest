package com.graduation.smartwebtest.auth;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 未登录可访问的找回密码接口；参数校验与限流在 Service 内统一处理。 */
@RestController
@RequestMapping("/api/v1/auth/password-reset")
public class PasswordResetController {
    private final PasswordResetService service;

    public PasswordResetController(PasswordResetService service) {
        this.service = service;
    }

    public record Request(String email) {}
    public record Confirm(String email, String code, String newPassword) {}

    @PostMapping("/request")
    public ResponseEntity<Map<String, Boolean>> request(@RequestBody(required = false) Request input,
                                                        HttpServletRequest servletRequest) {
        service.request(input == null ? null : input.email(), servletRequest.getRemoteAddr());
        return ResponseEntity.accepted().body(Map.of("accepted", true));
    }

    @PostMapping("/confirm")
    public Map<String, Boolean> confirm(@RequestBody(required = false) Confirm input) {
        service.confirm(input == null ? null : input.email(),
            input == null ? null : input.code(),
            input == null ? null : input.newPassword());
        return Map.of("reset", true);
    }
}
