package com.graduation.smartwebtest.auth;

import com.graduation.smartwebtest.api.ApiException;
import org.springframework.http.HttpStatus;

public final class AuthContext {
    public record Principal(long userId, String username, long workspaceId, String role) {}
    private static final ThreadLocal<Principal> CURRENT = new ThreadLocal<>();

    private AuthContext() {}

    public static void set(Principal principal) { CURRENT.set(principal); }
    public static void clear() { CURRENT.remove(); }
    public static Principal current() {
        Principal principal = CURRENT.get();
        if (principal == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请先登录");
        return principal;
    }
    public static Principal currentOrNull() { return CURRENT.get(); }
    public static Principal admin() {
        Principal principal = current();
        if (!"ADMIN".equals(principal.role()))
            throw new ApiException(HttpStatus.FORBIDDEN, "ADMIN_REQUIRED", "需要工作空间管理员权限");
        return principal;
    }
}
