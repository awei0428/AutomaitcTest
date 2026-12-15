package com.graduation.smartwebtest.notify;

import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.audit.AuditService;
import com.graduation.smartwebtest.auth.AuthContext;
import com.graduation.smartwebtest.settings.SecretCipher;
import java.util.Locale;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 工作空间 SMTP 配置与成员个人邮件通知偏好。SMTP 密码与模型 Key 一样只在本机加密保存。
 */
@Service
public class MailSettingsService {
    private static final Set<String> ENCRYPTIONS = Set.of("NONE", "STARTTLS", "SSL");
    private final JdbcTemplate jdbc;
    private final SecretCipher cipher;
    private final AuditService audit;

    public MailSettingsService(JdbcTemplate jdbc, SecretCipher cipher, AuditService audit) {
        this.jdbc = jdbc;
        this.cipher = cipher;
        this.audit = audit;
    }

    public record SmtpView(boolean enabled, String host, int port, String username, String from,
                           String encryption, boolean passwordConfigured, String adminEmail) {}
    public record SmtpUpdate(boolean enabled, String host, int port, String username, String password,
                             boolean clearPassword, String from, String encryption, String adminEmail) {}
    public record NotificationView(String notifyEmail, boolean autoSend, boolean ccAdmin,
                                   boolean smtpConfigured, String adminEmail) {}
    public record NotificationUpdate(String notifyEmail, boolean autoSend, boolean ccAdmin) {}
    public record MailConfig(boolean enabled, String host, int port, String username, String password,
                             String from, String encryption, String adminEmail) {
        public boolean configured() {
            return !host.isBlank() && !from.isBlank() && port > 0 && port <= 65535;
        }
    }

    private record Stored(boolean enabled, String host, int port, String username, String cipher,
                          String from, String encryption, String adminEmail) {}

    public SmtpView smtpView() {
        AuthContext.admin();
        Stored row = stored();
        return new SmtpView(row.enabled(), row.host(), row.port(), row.username(), row.from(),
            row.encryption(), row.cipher() != null && !row.cipher().isBlank(), row.adminEmail());
    }

    public NotificationView notificationView() {
        AuthContext.Principal user = AuthContext.current();
        Stored row = storedOwn(user.workspaceId());
        var preference = preference(user.workspaceId(), user.userId());
        return new NotificationView(preference.notifyEmail(), preference.autoSend(), preference.ccAdmin(),
            row.enabled() && !row.host().isBlank() && !row.from().isBlank(), adminEmail(user.workspaceId()));
    }

    @Transactional
    public SmtpView updateSmtp(SmtpUpdate input) {
        AuthContext.admin();
        String host = trim(input.host());
        String username = trim(input.username());
        String from = trim(input.from());
        String encryption = trim(input.encryption()).toUpperCase(Locale.ROOT);
        String adminEmail = trim(input.adminEmail());
        if (host.length() > 255 || !host.matches("[A-Za-z0-9._-]{0,255}"))
            invalid("SMTP 主机名不合法");
        if (input.port() < 1 || input.port() > 65535) invalid("SMTP 端口必须在 1 到 65535 之间");
        if (username.length() > 255) invalid("SMTP 用户名过长");
        if (!ENCRYPTIONS.contains(encryption)) invalid("请选择 SMTP 加密方式");
        if (!from.isEmpty() && !validEmail(from)) invalid("发件人邮箱格式不合法");
        if (!adminEmail.isEmpty() && !validEmail(adminEmail)) invalid("管理员接收邮箱格式不合法");
        if (input.enabled() && (host.isEmpty() || from.isEmpty()))
            invalid("启用邮件通知前请填写 SMTP 主机和发件人邮箱");
        if (input.password() != null && input.password().length() > 500) invalid("SMTP 密码过长");
        Stored old = stored();
        String passwordCipher = old.cipher();
        if (input.clearPassword()) passwordCipher = null;
        else if (input.password() != null && !input.password().isEmpty())
            passwordCipher = cipher.encrypt(input.password());
        long workspaceId = AuthContext.current().workspaceId();
        jdbc.update("UPDATE workspace_settings SET smtp_enabled=?, smtp_host=?, smtp_port=?, " +
                "smtp_username=?, smtp_password_cipher=?, smtp_from=?, smtp_encryption=?, " +
                "smtp_admin_email=?, updated_at=UTC_TIMESTAMP(3) WHERE workspace_id=?",
            input.enabled(), host, input.port(), username, passwordCipher, from, encryption,
            adminEmail, workspaceId);
        audit.record("MAIL_SMTP_UPDATE", "WORKSPACE", workspaceId,
            "保存 SMTP 配置：" + (host.isEmpty() ? "未填写主机" : host + ":" + input.port()) +
                "，邮件通知" + (input.enabled() ? "已启用" : "未启用"));
        return smtpView();
    }

    @Transactional
    public NotificationView updateNotification(NotificationUpdate input) {
        AuthContext.Principal user = AuthContext.current();
        String email = trim(input.notifyEmail());
        if (!email.isEmpty() && !validEmail(email)) invalid("接收邮箱格式不合法");
        if (email.length() > 255) invalid("接收邮箱过长");
        if (input.autoSend() && email.isEmpty()) invalid("开启自动发送前请填写接收邮箱");
        jdbc.update("INSERT INTO user_notification_setting(workspace_id,user_id,notify_email," +
                "auto_send,cc_admin,updated_at) VALUES (?,?,?,?,?,UTC_TIMESTAMP(3)) " +
                "ON DUPLICATE KEY UPDATE notify_email=VALUES(notify_email), auto_send=VALUES(auto_send), " +
                "cc_admin=VALUES(cc_admin), updated_at=UTC_TIMESTAMP(3)",
            user.workspaceId(), user.userId(), email.isEmpty() ? null : email,
            input.autoSend(), input.ccAdmin());
        audit.record("MAIL_NOTIFICATION_UPDATE", "USER", user.userId(),
            "更新个人邮件通知：自动发送" + (input.autoSend() ? "开启" : "关闭") +
                "，抄送管理员" + (input.ccAdmin() ? "开启" : "关闭"));
        return notificationView();
    }

    public MailConfig config(long workspaceId) {
        Stored row = storedOwn(workspaceId);
        return new MailConfig(row.enabled(), row.host(), row.port(), row.username(),
            row.cipher() == null ? "" : cipher.decrypt(row.cipher()), row.from(),
            row.encryption(), row.adminEmail());
    }

    public NotificationPreference preference(long workspaceId, long userId) {
        return jdbc.query("SELECT notify_email,auto_send,cc_admin FROM user_notification_setting " +
                "WHERE workspace_id=? AND user_id=?", (rs, row) -> new NotificationPreference(
                rs.getString("notify_email") == null ? "" : rs.getString("notify_email"),
                rs.getBoolean("auto_send"), rs.getBoolean("cc_admin")),
            workspaceId, userId).stream().findFirst()
            .orElse(new NotificationPreference("", false, false));
    }

    public record NotificationPreference(String notifyEmail, boolean autoSend, boolean ccAdmin) {}

    public String adminEmail(long workspaceId) {
        String configured = storedOwn(workspaceId).adminEmail();
        if (!configured.isBlank()) return configured;
        return jdbc.query("SELECT n.notify_email FROM workspace_member m " +
                "JOIN user_notification_setting n ON n.workspace_id=m.workspace_id AND n.user_id=m.user_id " +
                "WHERE m.workspace_id=? AND m.role='ADMIN' AND n.notify_email IS NOT NULL " +
                "AND n.notify_email<>'' ORDER BY m.user_id LIMIT 1",
            (rs, row) -> rs.getString(1), workspaceId).stream().findFirst().orElse("");
    }

    private Stored stored() { return storedOwn(AuthContext.current().workspaceId()); }

    private Stored storedOwn(long workspaceId) {
        return jdbc.queryForObject("SELECT smtp_enabled,smtp_host,smtp_port,smtp_username," +
                "smtp_password_cipher,smtp_from,smtp_encryption,smtp_admin_email " +
                "FROM workspace_settings WHERE workspace_id=?",
            (rs, row) -> new Stored(rs.getBoolean("smtp_enabled"), rs.getString("smtp_host"),
                rs.getInt("smtp_port"), rs.getString("smtp_username"),
                rs.getString("smtp_password_cipher"), rs.getString("smtp_from"),
                rs.getString("smtp_encryption"), rs.getString("smtp_admin_email")),
            workspaceId);
    }

    public static boolean validEmail(String value) {
        return value != null && value.length() <= 255 &&
            value.matches("[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?" +
                "(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+");
    }

    private static String trim(String value) { return value == null ? "" : value.trim(); }

    private static void invalid(String message) {
        throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", message);
    }
}
