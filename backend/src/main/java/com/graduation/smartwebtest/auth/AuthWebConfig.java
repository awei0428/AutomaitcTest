package com.graduation.smartwebtest.auth;

import com.graduation.smartwebtest.api.ApiException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Component
public class AuthWebConfig implements WebMvcConfigurer {
    private final AuthService auth;
    public AuthWebConfig(AuthService auth) { this.auth = auth; }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                String path = request.getRequestURI();
                if (!path.startsWith("/api/v1/")) return true;
                if (!request.getMethod().equals("GET") && !request.getMethod().equals("HEAD") &&
                    !"1".equals(request.getHeader("X-Webtest-Request")))
                    throw new ApiException(HttpStatus.FORBIDDEN, "REQUEST_HEADER_REQUIRED", "请求缺少安全标识");
                if (path.equals("/api/v1/health") || path.equals("/api/v1/auth/status") ||
                    path.equals("/api/v1/auth/bootstrap") || path.equals("/api/v1/auth/login") ||
                    path.equals("/api/v1/auth/password-reset/request") ||
                    path.equals("/api/v1/auth/password-reset/confirm")) return true;
                AuthContext.Principal principal = auth.fromSession(cookie(request));
                if (principal == null)
                    throw new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请先登录");
                AuthContext.set(principal);
                if ("VIEWER".equals(principal.role()) && !path.startsWith("/api/v1/auth/") &&
                    !request.getMethod().equals("GET") && !request.getMethod().equals("HEAD") &&
                    !request.getMethod().equals("OPTIONS")) {
                    throw new ApiException(HttpStatus.FORBIDDEN, "READ_ONLY_MEMBER", "只读成员不能修改数据");
                }
                return true;
            }

            @Override
            public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                        Object handler, Exception exception) {
                AuthContext.clear();
            }
        });
    }

    public static String cookie(HttpServletRequest request) {
        if (request.getCookies() == null) return null;
        for (Cookie cookie : request.getCookies())
            if ("webtest_session".equals(cookie.getName())) return cookie.getValue();
        return null;
    }
}
