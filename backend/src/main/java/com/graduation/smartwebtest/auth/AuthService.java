package com.graduation.smartwebtest.auth;

import com.graduation.smartwebtest.api.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int SESSION_HOURS = 12;
    private final JdbcTemplate jdbc;

    public AuthService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record LoginResult(String token, AuthContext.Principal user) {}
    public record WorkspaceInfo(String id, String name, String role) {}
    public record UserInfo(String id, String username, String role, String status) {}

    public boolean setupRequired() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM app_user", Long.class) == 0;
    }

    @Transactional
    public LoginResult bootstrap(String username, String password, String workspaceName) {
        jdbc.queryForObject("SELECT id FROM workspace WHERE id=1 FOR UPDATE", Long.class);
        if (!setupRequired()) throw new ApiException(HttpStatus.CONFLICT, "SETUP_COMPLETE", "管理员已创建");
        validateCredentials(username, password);
        String name = workspaceName == null ? "" : workspaceName.trim();
        if (name.isBlank() || name.length() > 100) invalid("工作空间名称不合法");
        jdbc.update("UPDATE workspace SET name=? WHERE id=1", name);
        long userId = insertUser(username, password);
        jdbc.update("INSERT INTO workspace_member(workspace_id,user_id,role) VALUES (1,?,'ADMIN')", userId);
        return session(userId, 1);
    }

    @Transactional
    public LoginResult login(String username, String password) {
        var rows = jdbc.query("SELECT id,password_hash FROM app_user WHERE username=? AND status='ACTIVE'",
            (rs, n) -> new Object[] { rs.getLong(1), rs.getString(2) }, username);
        if (rows.size() != 1 || !verify(password, (String) rows.get(0)[1]))
            throw new ApiException(HttpStatus.UNAUTHORIZED, "LOGIN_FAILED", "用户名或密码错误");
        long userId = (long) rows.get(0)[0];
        Long workspaceId = jdbc.query("SELECT workspace_id FROM workspace_member WHERE user_id=? ORDER BY workspace_id LIMIT 1",
            (rs, n) -> rs.getLong(1), userId).stream().findFirst().orElse(null);
        if (workspaceId == null) throw new ApiException(HttpStatus.FORBIDDEN, "NO_WORKSPACE", "账号尚未加入工作空间");
        return session(userId, workspaceId);
    }

    public AuthContext.Principal fromSession(String token) {
        if (token == null || token.isBlank()) return null;
        return jdbc.query("SELECT u.id,u.username,s.workspace_id,m.role FROM auth_session s " +
            "JOIN app_user u ON u.id=s.user_id AND u.status='ACTIVE' " +
            "JOIN workspace_member m ON m.user_id=u.id AND m.workspace_id=s.workspace_id " +
            "WHERE s.token_hash=? AND s.expires_at>UTC_TIMESTAMP(3)",
            (rs, n) -> new AuthContext.Principal(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getString(4)),
            sha(token)).stream().findFirst().orElse(null);
    }

    public AuthContext.Principal fromMcpToken(String token) {
        if (token == null || token.isBlank()) return null;
        return jdbc.query("SELECT u.id,u.username,t.workspace_id,m.role FROM mcp_access_token t " +
            "JOIN app_user u ON u.id=t.user_id AND u.status='ACTIVE' " +
            "JOIN workspace_member m ON m.user_id=u.id AND m.workspace_id=t.workspace_id " +
            "WHERE t.token_hash=?", (rs, n) -> new AuthContext.Principal(
                rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getString(4)),
            sha(token)).stream().findFirst().orElse(null);
    }

    public void logout(String token) {
        if (token != null && !token.isBlank()) jdbc.update("DELETE FROM auth_session WHERE token_hash=?", sha(token));
    }

    public List<WorkspaceInfo> workspaces() {
        long userId = AuthContext.current().userId();
        return jdbc.query("SELECT w.id,w.name,m.role FROM workspace w JOIN workspace_member m ON m.workspace_id=w.id " +
            "WHERE m.user_id=? ORDER BY w.id", (rs, n) -> new WorkspaceInfo(
                Long.toString(rs.getLong(1)), rs.getString(2), rs.getString(3)), userId);
    }

    @Transactional
    public WorkspaceInfo createWorkspace(String name) {
        AuthContext.Principal admin = AuthContext.admin();
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isBlank() || trimmed.length() > 100) invalid("工作空间名称不合法");
        jdbc.update("INSERT INTO workspace(name,created_at) VALUES (?,UTC_TIMESTAMP(3))", trimmed);
        Long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO workspace_settings(workspace_id,updated_at) VALUES (?,UTC_TIMESTAMP(3))", id);
        jdbc.update("INSERT INTO workspace_member(workspace_id,user_id,role) VALUES (?,?,'ADMIN')", id, admin.userId());
        return new WorkspaceInfo(Long.toString(id), trimmed, "ADMIN");
    }

    public AuthContext.Principal switchWorkspace(String token, long workspaceId) {
        AuthContext.Principal user = AuthContext.current();
        if (jdbc.queryForObject("SELECT COUNT(*) FROM workspace_member WHERE user_id=? AND workspace_id=?",
            Long.class, user.userId(), workspaceId) == 0)
            throw new ApiException(HttpStatus.FORBIDDEN, "WORKSPACE_FORBIDDEN", "无权进入此工作空间");
        jdbc.update("UPDATE auth_session SET workspace_id=? WHERE token_hash=?", workspaceId, sha(token));
        return fromSession(token);
    }

    public List<UserInfo> users() {
        long workspaceId = AuthContext.admin().workspaceId();
        return jdbc.query("SELECT u.id,u.username,m.role,u.status FROM app_user u " +
            "JOIN workspace_member m ON m.user_id=u.id WHERE m.workspace_id=? ORDER BY u.id",
            (rs, n) -> new UserInfo(Long.toString(rs.getLong(1)), rs.getString(2), rs.getString(3), rs.getString(4)),
            workspaceId);
    }

    @Transactional
    public UserInfo createUser(String username, String password, String role) {
        long workspaceId = AuthContext.admin().workspaceId();
        validateCredentials(username, password);
        if (!"USER".equals(role) && !"ADMIN".equals(role)) invalid("角色不合法");
        if (jdbc.queryForObject("SELECT COUNT(*) FROM app_user WHERE username=?", Long.class, username) > 0)
            throw new ApiException(HttpStatus.CONFLICT, "USERNAME_EXISTS", "用户名已存在");
        long id = insertUser(username, password);
        jdbc.update("INSERT INTO workspace_member(workspace_id,user_id,role) VALUES (?,?,?)", workspaceId, id, role);
        return new UserInfo(Long.toString(id), username, role, "ACTIVE");
    }

    @Transactional
    public void updateRole(long userId, String role) {
        long workspaceId = managedWorkspace(userId);
        if (!"USER".equals(role) && !"ADMIN".equals(role)) invalid("角色不合法");
        jdbc.update("UPDATE workspace_member SET role=? WHERE user_id=? AND workspace_id=?",
            role, userId, workspaceId);
    }

    @Transactional
    public void resetPassword(long userId, String password) {
        managedWorkspace(userId);
        if (password == null || password.length() < 10 || password.length() > 128)
            invalid("密码需为 10–128 位");
        if (jdbc.queryForObject("SELECT COUNT(*) FROM workspace_member WHERE user_id=?",
            Long.class, userId) != 1)
            throw new ApiException(HttpStatus.CONFLICT, "SHARED_ACCOUNT",
                "该账号属于多个工作空间，不能在单个空间中重置其密码");
        jdbc.update("UPDATE app_user SET password_hash=? WHERE id=?", hashPassword(password), userId);
        jdbc.update("DELETE FROM auth_session WHERE user_id=?", userId);
        jdbc.update("DELETE FROM mcp_access_token WHERE user_id=?", userId);
    }

    private long managedWorkspace(long userId) {
        AuthContext.Principal admin = AuthContext.admin();
        long workspaceId = admin.workspaceId();
        if (admin.userId() == userId)
            throw new ApiException(HttpStatus.CONFLICT, "SELF_MANAGEMENT", "请由其他管理员管理此账号");
        jdbc.queryForObject("SELECT id FROM workspace WHERE id=? FOR UPDATE", Long.class, workspaceId);
        if (jdbc.query("SELECT role FROM workspace_member WHERE user_id=? AND workspace_id=? FOR UPDATE",
            (rs, row) -> rs.getString(1), admin.userId(), workspaceId).stream().noneMatch("ADMIN"::equals))
            throw new ApiException(HttpStatus.FORBIDDEN, "ADMIN_REQUIRED", "需要工作空间管理员权限");
        if (jdbc.queryForObject("SELECT COUNT(*) FROM workspace_member WHERE user_id=? AND workspace_id=?",
            Long.class, userId, workspaceId) == 0)
            throw new ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "当前空间没有该成员");
        return workspaceId;
    }

    @Transactional
    public String rotateMcpToken() {
        AuthContext.Principal user = AuthContext.current();
        String token = randomToken();
        jdbc.update("DELETE FROM mcp_access_token WHERE user_id=? AND workspace_id=?", user.userId(), user.workspaceId());
        jdbc.update("INSERT INTO mcp_access_token(token_hash,user_id,workspace_id,created_at) " +
            "VALUES (?,?,?,UTC_TIMESTAMP(3))", sha(token), user.userId(), user.workspaceId());
        return token;
    }

    public void revokeMcpToken() {
        AuthContext.Principal user = AuthContext.current();
        jdbc.update("DELETE FROM mcp_access_token WHERE user_id=? AND workspace_id=?", user.userId(), user.workspaceId());
    }

    private LoginResult session(long userId, long workspaceId) {
        String token = randomToken();
        jdbc.update("INSERT INTO auth_session(token_hash,user_id,workspace_id,expires_at) " +
            "VALUES (?,?,?,DATE_ADD(UTC_TIMESTAMP(3),INTERVAL ? HOUR))",
            sha(token), userId, workspaceId, SESSION_HOURS);
        return new LoginResult(token, fromSession(token));
    }

    private long insertUser(String username, String password) {
        jdbc.update("INSERT INTO app_user(username,password_hash,created_at) VALUES (?,?,UTC_TIMESTAMP(3))",
            username, hashPassword(password));
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private static void validateCredentials(String username, String password) {
        if (username == null || !username.matches("[A-Za-z0-9._-]{3,80}") ||
            password == null || password.length() < 10 || password.length() > 128)
            invalid("用户名需为 3–80 位字母数字或 ._-；密码需为 10–128 位");
    }

    private static String hashPassword(String password) {
        byte[] salt = new byte[16]; RANDOM.nextBytes(salt);
        return "pbkdf2$210000$" + Base64.getEncoder().encodeToString(salt) + "$" +
            Base64.getEncoder().encodeToString(derive(password, salt));
    }

    private static boolean verify(String password, String encoded) {
        if (password == null || encoded == null) return false;
        String[] parts = encoded.split("\\$");
        if (parts.length != 4 || !parts[0].equals("pbkdf2")) return false;
        try { return MessageDigest.isEqual(Base64.getDecoder().decode(parts[3]),
            derive(password, Base64.getDecoder().decode(parts[2]))); }
        catch (RuntimeException error) { return false; }
    }

    private static byte[] derive(String password, byte[] salt) {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 210000, 256);
        try { return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(); }
        catch (Exception error) { throw new IllegalStateException("密码哈希不可用", error); }
        finally { spec.clearPassword(); }
    }

    private static String randomToken() {
        byte[] bytes = new byte[32]; RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String sha(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception error) { throw new IllegalStateException("会话哈希不可用", error); }
    }

    private static void invalid(String message) {
        throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", message);
    }
}
