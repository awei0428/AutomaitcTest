package com.graduation.smartwebtest.auth;

import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.audit.AuditService;
import com.graduation.smartwebtest.notify.MailSettingsService;
import com.graduation.smartwebtest.notify.SmtpMailer;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 邮箱验证码找回密码。请求阶段不暴露账号是否存在；验证码只保存哈希，且有有效期、
 * 尝试次数、重发冷却和小时级限流。重置成功会撤销该账号的全部会话与 MCP 令牌。
 */
@Service
public class PasswordResetService {
    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);
    private static final int MAX_REQUESTS_PER_IP_HOUR = 20;

    private final JdbcTemplate jdbc;
    private final MailSettingsService mailSettings;
    private final SmtpMailer mailer;
    private final AuditService audit;
    private final TransactionTemplate transactions;
    private final int ttlMinutes;
    private final int cooldownSeconds;
    private final int maxAttempts;
    private final int maxPerHour;

    public PasswordResetService(JdbcTemplate jdbc, MailSettingsService mailSettings, SmtpMailer mailer,
                                AuditService audit, TransactionTemplate transactions,
                                @Value("${app.auth.password-reset.ttl-minutes:10}") int ttlMinutes,
                                @Value("${app.auth.password-reset.resend-cooldown-seconds:60}") int cooldownSeconds,
                                @Value("${app.auth.password-reset.max-attempts:5}") int maxAttempts,
                                @Value("${app.auth.password-reset.max-per-hour:5}") int maxPerHour) {
        this.jdbc = jdbc;
        this.mailSettings = mailSettings;
        this.mailer = mailer;
        this.audit = audit;
        this.transactions = transactions;
        this.ttlMinutes = clamp(ttlMinutes, 1, 60);
        this.cooldownSeconds = clamp(cooldownSeconds, 0, 600);
        this.maxAttempts = clamp(maxAttempts, 1, 10);
        this.maxPerHour = clamp(maxPerHour, 1, 50);
    }

    private record Account(long id, String username, String email) {}
    private record ResetRow(long id, long userId, String codeHash, int attempts, Instant expiresAt) {}
    private record Membership(long workspaceId, String role) {}

    /** 发送验证码；无论邮箱是否已绑定账号，调用方都得到相同的成功响应。 */
    public void request(String rawEmail, String ip) {
        String email = AuthService.normalizeEmail(rawEmail);
        if (!AuthService.validEmail(email)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "邮箱格式不合法");
        }
        requireSmtpConfigured();
        Account account = findAccount(email);
        if (account == null) {
            log.info("密码找回请求未匹配已绑定账号 email={}", mask(email));
            return;
        }
        if (recent(account.id()) || hourlyForUser(account.id()) >= maxPerHour ||
            hourlyForIp(ip) >= MAX_REQUESTS_PER_IP_HOUR) {
            log.info("密码找回请求触发限流 userId={}", account.id());
            return;
        }
        String code = PasswordResetCode.generate();
        long codeId = insertCode(account, email, PasswordResetCode.hash(code), ip);
        try {
            MailSettingsService.MailConfig config = resolveMailConfig(account.id());
            mailer.send(config, List.of(email), List.of(), "[WebTest] 找回密码验证码",
                html(code, account.username()), null, null);
            log.info("已发送找回密码验证码 userId={} email={}", account.id(), mask(email));
        } catch (RuntimeException error) {
            jdbc.update("DELETE FROM password_reset_code WHERE id=?", codeId);
            log.warn("找回密码验证码发送失败 userId={} email={}", account.id(), mask(email), error);
        }
    }

    /** 校验验证码并设置新密码；错误提示统一为“验证码错误或已过期”，避免泄露内部状态。 */
    public void confirm(String rawEmail, String rawCode, String newPassword) {
        String email = AuthService.normalizeEmail(rawEmail);
        if (!AuthService.validEmail(email)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "邮箱格式不合法");
        }
        if (newPassword == null || newPassword.length() < 10 || newPassword.length() > 128) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "新密码需为 10–128 位");
        }
        String code = rawCode == null ? "" : rawCode.trim();
        if (!code.matches("\\d{6}")) throw invalidCode();
        List<ResetRow> rows = jdbc.query("SELECT id,user_id,code_hash,attempts,expires_at " +
                "FROM password_reset_code WHERE email=? AND used_at IS NULL ORDER BY id DESC LIMIT 1",
            (rs, n) -> new ResetRow(rs.getLong("id"), rs.getLong("user_id"), rs.getString("code_hash"),
                rs.getInt("attempts"),
                rs.getObject("expires_at", LocalDateTime.class).toInstant(ZoneOffset.UTC)),
            email);
        if (rows.isEmpty()) throw invalidCode();
        ResetRow row = rows.get(0);
        if (row.attempts() >= maxAttempts || row.expiresAt().isBefore(Instant.now())) throw invalidCode();
        if (!PasswordResetCode.verify(code, row.codeHash())) {
            // 失败尝试不放在事务里，否则抛异常会回滚计数，攻击者可以无限猜。
            jdbc.update("UPDATE password_reset_code SET attempts = attempts + 1 WHERE id = ?", row.id());
            throw invalidCode();
        }
        Account account = findAccountById(row.userId());
        if (account == null) throw invalidCode();
        transactions.execute(status -> {
            // 先抢占验证码：并发提交同一个验证码时只有一个请求能成功。
            int claimed = jdbc.update("UPDATE password_reset_code SET used_at=UTC_TIMESTAMP(3) " +
                "WHERE id=? AND used_at IS NULL", row.id());
            if (claimed == 0) throw invalidCode();
            jdbc.update("UPDATE app_user SET password_hash=? WHERE id=?",
                AuthService.hashPassword(newPassword), account.id());
            jdbc.update("DELETE FROM auth_session WHERE user_id=?", account.id());
            jdbc.update("DELETE FROM mcp_access_token WHERE user_id=?", account.id());
            jdbc.update("UPDATE password_reset_code SET used_at=UTC_TIMESTAMP(3) " +
                "WHERE user_id=? AND used_at IS NULL", account.id());
            return null;
        });
        recordAudit(account);
    }

    private void requireSmtpConfigured() {
        Long ready = jdbc.queryForObject("SELECT COUNT(*) FROM workspace_settings " +
            "WHERE smtp_enabled=1 AND smtp_host<>'' AND smtp_from<>''", Long.class);
        if (ready == null || ready == 0) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "MAIL_NOT_CONFIGURED",
                "本机尚未配置可用的 SMTP 邮件服务，无法发送验证码；请联系管理员在设置页配置邮件服务");
        }
    }

    private Account findAccount(String email) {
        return jdbc.query("SELECT id,username,email FROM app_user WHERE email=? AND status='ACTIVE'",
            (rs, n) -> new Account(rs.getLong("id"), rs.getString("username"), rs.getString("email")),
            email).stream().findFirst().orElse(null);
    }

    private Account findAccountById(long userId) {
        return jdbc.query("SELECT id,username,email FROM app_user WHERE id=? AND status='ACTIVE'",
            (rs, n) -> new Account(rs.getLong("id"), rs.getString("username"), rs.getString("email")),
            userId).stream().findFirst().orElse(null);
    }

    private boolean recent(long userId) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM password_reset_code " +
            "WHERE user_id=? AND created_at > DATE_SUB(UTC_TIMESTAMP(3), INTERVAL ? SECOND)",
            Long.class, userId, cooldownSeconds);
        return count != null && count > 0;
    }

    private long hourlyForUser(long userId) {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM password_reset_code " +
            "WHERE user_id=? AND created_at > DATE_SUB(UTC_TIMESTAMP(3), INTERVAL 1 HOUR)",
            Long.class, userId);
        return count == null ? 0 : count;
    }

    private long hourlyForIp(String ip) {
        if (ip == null || ip.isBlank()) return 0;
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM password_reset_code " +
            "WHERE request_ip=? AND created_at > DATE_SUB(UTC_TIMESTAMP(3), INTERVAL 1 HOUR)",
            Long.class, truncate(ip, 64));
        return count == null ? 0 : count;
    }

    private long insertCode(Account account, String email, String codeHash, String ip) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO password_reset_code(user_id,email,code_hash,request_ip,attempts," +
                "expires_at,created_at) VALUES (?,?,?,?,0," +
                "DATE_ADD(UTC_TIMESTAMP(3), INTERVAL ? MINUTE),UTC_TIMESTAMP(3))",
                Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, account.id());
            statement.setString(2, email);
            statement.setString(3, codeHash);
            statement.setString(4, ip == null || ip.isBlank() ? "unknown" : truncate(ip, 64));
            statement.setInt(5, ttlMinutes);
            return statement;
        }, keys);
        return keys.getKey().longValue();
    }

    private MailSettingsService.MailConfig resolveMailConfig(long userId) {
        List<Long> ownWorkspaces = jdbc.queryForList(
            "SELECT workspace_id FROM workspace_member WHERE user_id=? ORDER BY workspace_id",
            Long.class, userId);
        for (Long workspaceId : ownWorkspaces) {
            MailSettingsService.MailConfig config = mailSettings.config(workspaceId);
            if (usable(config)) return config;
        }
        List<Long> enabledWorkspaces = jdbc.queryForList(
            "SELECT workspace_id FROM workspace_settings WHERE smtp_enabled=1 " +
                "AND smtp_host<>'' AND smtp_from<>'' ORDER BY workspace_id", Long.class);
        for (Long workspaceId : enabledWorkspaces) {
            MailSettingsService.MailConfig config = mailSettings.config(workspaceId);
            if (usable(config)) return config;
        }
        throw new IllegalStateException("工作空间 SMTP 配置不完整");
    }

    private static boolean usable(MailSettingsService.MailConfig config) {
        if (!config.enabled() || !config.configured()) return false;
        return config.username() == null || config.username().isBlank() || !config.password().isBlank();
    }

    private void recordAudit(Account account) {
        List<Membership> memberships = jdbc.query("SELECT workspace_id,role FROM workspace_member " +
                "WHERE user_id=? ORDER BY workspace_id LIMIT 1",
            (rs, n) -> new Membership(rs.getLong("workspace_id"), rs.getString("role")), account.id());
        if (memberships.isEmpty()) return;
        Membership membership = memberships.get(0);
        audit.record(new AuthContext.Principal(account.id(), account.username(),
                membership.workspaceId(), membership.role()),
            "PASSWORD_RESET_EMAIL", "USER", account.id(),
            "通过邮箱验证码重置密码，已撤销全部会话与 MCP 令牌");
    }

    private String html(String code, String username) {
        return "<div style=\"font-family:'Microsoft YaHei',Arial,sans-serif;color:#272a31;line-height:1.6\">" +
            "<h2 style=\"color:#373157\">WebTest 找回密码</h2>" +
            "<p>你好，" + escape(username) + "：</p>" +
            "<p>你正在重置 WebTest 工作台密码，验证码是：</p>" +
            "<p style=\"font-size:26px;letter-spacing:6px;font-weight:bold;color:#373157\">" +
            code + "</p>" +
            "<p>验证码 " + ttlMinutes + " 分钟内有效，只能使用一次。密码重置后，原有登录会话和 " +
            "MCP 访问令牌会全部失效。</p>" +
            "<p>如果这不是你本人的操作，请忽略这封邮件，你的密码不会被修改。</p>" +
            "<p style=\"color:#777;font-size:12px\">本邮件由 WebTest 本地部署自动发送，请勿回复。</p>" +
            "</div>";
    }

    private static String escape(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String mask(String email) {
        if (email == null || email.isBlank()) return "";
        int at = email.indexOf('@');
        if (at <= 1) return "***" + (at >= 0 ? email.substring(at) : "");
        return email.charAt(0) + "***" + email.substring(at);
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static ApiException invalidCode() {
        return new ApiException(HttpStatus.BAD_REQUEST, "AUTH_CODE_INVALID",
            "验证码错误或已过期，请重新获取");
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
