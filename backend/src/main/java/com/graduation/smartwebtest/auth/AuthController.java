package com.graduation.smartwebtest.auth;

import com.graduation.smartwebtest.api.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AuthService auth;
    public AuthController(AuthService auth) { this.auth = auth; }

    public record Credentials(String username, String password, String workspaceName) {}
    public record NewUser(String username, String password, String role, String email) {}
    public record MemberRole(String role) {}
    public record MemberPassword(String password) {}
    public record MemberEmail(String email) {}
    public record WorkspaceName(String name) {}
    public record Status(boolean setupRequired, AuthContext.Principal user,
                         List<AuthService.WorkspaceInfo> workspaces) {}

    @GetMapping("/status")
    public Status status(HttpServletRequest request) {
        AuthContext.Principal user = auth.fromSession(AuthWebConfig.cookie(request));
        if (user == null) return new Status(auth.setupRequired(), null, List.of());
        AuthContext.set(user);
        try { return new Status(false, user, auth.workspaces()); }
        finally { AuthContext.clear(); }
    }

    @PostMapping("/bootstrap")
    public ResponseEntity<Status> bootstrap(@RequestBody Credentials input) {
        return session(auth.bootstrap(input.username(), input.password(), input.workspaceName()));
    }

    @PostMapping("/login")
    public ResponseEntity<Status> login(@RequestBody Credentials input) {
        return session(auth.login(input.username(), input.password()));
    }

    @PostMapping("/logout")
    public ResponseEntity<Map<String, Boolean>> logout(HttpServletRequest request) {
        auth.logout(AuthWebConfig.cookie(request));
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO))
            .body(Map.of("loggedOut", true));
    }

    @GetMapping("/me")
    public Status me() {
        return new Status(false, AuthContext.current(), auth.workspaces());
    }

    @GetMapping("/workspaces")
    public List<AuthService.WorkspaceInfo> workspaces() { return auth.workspaces(); }

    @PostMapping("/workspaces")
    public AuthService.WorkspaceInfo createWorkspace(@RequestBody WorkspaceName input) {
        return auth.createWorkspace(input.name());
    }

    @PostMapping("/workspaces/{workspaceId}/switch")
    public Status switchWorkspace(@PathVariable long workspaceId, HttpServletRequest request) {
        AuthContext.Principal user = auth.switchWorkspace(AuthWebConfig.cookie(request), workspaceId);
        AuthContext.set(user);
        return new Status(false, user, auth.workspaces());
    }

    @GetMapping("/users")
    public List<AuthService.UserInfo> users() { return auth.users(); }

    @PostMapping("/users")
    public AuthService.UserInfo createUser(@RequestBody NewUser input) {
        return auth.createUser(input.username(), input.password(), input.role(), input.email());
    }

    @PutMapping("/users/{id}/email")
    public Map<String, Boolean> updateEmail(@PathVariable long id, @RequestBody MemberEmail input) {
        auth.updateMemberEmail(id, input.email());
        return Map.of("updated", true);
    }

    @PutMapping("/users/{id}/role")
    public Map<String, Boolean> updateRole(@PathVariable long id, @RequestBody MemberRole input) {
        auth.updateRole(id, input.role());
        return Map.of("updated", true);
    }

    @PutMapping("/users/{id}/password")
    public Map<String, Boolean> resetPassword(@PathVariable long id, @RequestBody MemberPassword input) {
        auth.resetPassword(id, input.password());
        return Map.of("updated", true);
    }

    @PostMapping("/mcp-token/rotate")
    public Map<String, String> rotateMcpToken() { return Map.of("token", auth.rotateMcpToken()); }

    @DeleteMapping("/mcp-token")
    public Map<String, Boolean> revokeMcpToken() {
        auth.revokeMcpToken();
        return Map.of("revoked", true);
    }

    private ResponseEntity<Status> session(AuthService.LoginResult result) {
        AuthContext.set(result.user());
        try {
            return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE,
                cookie(result.token(), Duration.ofHours(12)))
                .body(new Status(false, result.user(), auth.workspaces()));
        } finally { AuthContext.clear(); }
    }

    private static String cookie(String token, Duration maxAge) {
        return ResponseCookie.from("webtest_session", token).httpOnly(true).sameSite("Strict")
            .path("/").maxAge(maxAge).build().toString();
    }
}
