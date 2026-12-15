package com.graduation.smartwebtest.notify;

import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.audit.AuditService;
import com.graduation.smartwebtest.auth.AuthContext;
import com.graduation.smartwebtest.execution.ReportExporter;
import com.graduation.smartwebtest.execution.ReportResponse;
import com.graduation.smartwebtest.execution.RunRepository;
import com.graduation.smartwebtest.execution.RunResponse;
import com.graduation.smartwebtest.settings.SettingsService;
import jakarta.annotation.PreDestroy;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 测试结束后按成员偏好发送 HTML 测试报告。邮件失败只记录在执行记录中，不改变测试结论。
 */
@Service
public class ReportMailService {
    private static final Logger log = LoggerFactory.getLogger(ReportMailService.class);
    private final RunRepository runs;
    private final MailSettingsService mailSettings;
    private final ReportExporter exporter;
    private final SettingsService settings;
    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final SmtpMailer mailer;
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(1, 1, 0,
        TimeUnit.SECONDS, new ArrayBlockingQueue<>(16), runnable -> {
            Thread thread = new Thread(runnable, "report-mail-worker");
            thread.setDaemon(true);
            return thread;
        });

    public ReportMailService(RunRepository runs, MailSettingsService mailSettings,
                             ReportExporter exporter, SettingsService settings,
                             JdbcTemplate jdbc, AuditService audit, SmtpMailer mailer) {
        this.runs = runs;
        this.mailSettings = mailSettings;
        this.exporter = exporter;
        this.settings = settings;
        this.jdbc = jdbc;
        this.audit = audit;
        this.mailer = mailer;
    }

    public void queueAfterRun(long runId, AuthContext.Principal principal) {
        try {
            workers.execute(() -> {
                AuthContext.set(principal);
                try { sendReport(runId); }
                catch (RuntimeException error) {
                    log.warn("测试报告邮件发送失败 run={}", runId, error);
                } finally { AuthContext.clear(); }
            });
        } catch (RejectedExecutionException error) {
            markMail(runId, "FAILED", null, "邮件发送队列已满", false);
        }
    }

    public void sendTest(String to) {
        AuthContext.Principal principal = AuthContext.current();
        MailSettingsService.MailConfig config = mailSettings.config(principal.workspaceId());
        if (!config.configured()) throw new ApiException(HttpStatus.CONFLICT,
            "MAIL_NOT_CONFIGURED", "请先保存 SMTP 主机和发件人邮箱");
        String html = "<html><body style=\"font-family:'Microsoft YaHei',Arial,sans-serif;color:#272a31;\">" +
            "<h2 style=\"color:#373157;\">WebTest 邮件服务测试</h2>" +
            "<p>这是一封由 WebTest 工作台发送的测试邮件。收到此邮件说明 SMTP 配置可用。</p>" +
            "<p style=\"color:#6b707c;font-size:12px;\">工作空间：" + principal.workspaceId() +
            " · 操作账号：" + escape(principal.username()) + "</p></body></html>";
        try {
            mailer.send(config, List.of(to), List.of(),
                "[WebTest] 邮件服务测试", html, null, null);
        } catch (RuntimeException error) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "MAIL_SEND_FAILED",
                "测试邮件发送失败：" + (error.getMessage() == null ? "请核对 SMTP 配置" : error.getMessage()));
        }
        audit.record("MAIL_SMTP_TEST", "WORKSPACE", principal.workspaceId(), "发送 SMTP 测试邮件到 " + to);
    }

    private void sendReport(long runId) {
        AuthContext.Principal principal = AuthContext.current();
        MailSettingsService.NotificationPreference preference =
            mailSettings.preference(principal.workspaceId(), principal.userId());
        if (!preference.autoSend()) {
            markMail(runId, "DISABLED", null, null, false);
            return;
        }
        if (preference.notifyEmail() == null || preference.notifyEmail().isBlank()) {
            markMail(runId, "NO_RECIPIENT", null, "未填写个人接收邮箱", false);
            return;
        }
        MailSettingsService.MailConfig config = mailSettings.config(principal.workspaceId());
        if (!config.enabled() || !config.configured()) {
            markMail(runId, "NOT_CONFIGURED", preference.notifyEmail(), "工作空间 SMTP 未启用或配置不完整", false);
            return;
        }
        ReportResponse report = runs.report(runId).orElse(null);
        if (report == null) {
            markMail(runId, "FAILED", preference.notifyEmail(), "报告不存在", false);
            return;
        }
        RunResponse run = report.run();
        String title = settings.config().reportTitle();
        String analysis = report.aiAnalysis();
        String html = exporter.html(report, title, analysis);
        byte[] pdf = null;
        try {
            pdf = exporter.export(report, "pdf", null, analysis);
        } catch (RuntimeException error) {
            log.warn("PDF 附件生成失败，仅发送 HTML 报告 run={}", runId, error);
        }
        List<String> cc = List.of();
        if (preference.ccAdmin()) {
            String admin = mailSettings.adminEmail(principal.workspaceId());
            if (admin != null && !admin.isBlank() && !admin.equalsIgnoreCase(preference.notifyEmail()))
                cc = List.of(admin);
        }
        String recipient = preference.notifyEmail() + (cc.isEmpty() ? "" : "；抄送 " + String.join(",", cc));
        markMail(runId, "SENDING", recipient, null, false);
        try {
            String subject = "[WebTest] " + ("PASSED".equals(run.status()) ? "通过" : "失败") +
                " · 测试报告 #" + run.id() + " · " + safeSubject(report.caseTitle());
            mailer.send(config, List.of(preference.notifyEmail()), cc, subject, html,
                pdf, pdf == null ? null : "webtest-report-" + run.id() + ".pdf");
            markMail(runId, "SENT", recipient, null, true);
            audit.record(principal, "REPORT_MAIL_SENT", "RUN", runId, "发送测试报告邮件到 " + recipient);
        } catch (RuntimeException error) {
            String message = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
            markMail(runId, "FAILED", recipient, message, false);
            audit.record(principal, "REPORT_MAIL_FAILED", "RUN", runId,
                "测试报告邮件发送失败：" + message);
            throw error;
        }
    }

    private void markMail(long runId, String status, String recipient, String error, boolean sent) {
        jdbc.update("UPDATE test_run SET mail_status=?, mail_recipient=?, mail_error=?, " +
                "mail_sent_at=" + (sent ? "UTC_TIMESTAMP(3)" : "NULL") + " WHERE id=?",
            status, truncate(recipient, 500), truncate(error, 500), runId);
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static String safeSubject(String value) {
        if (value == null) return "";
        String trimmed = value.replace('\r', ' ').replace('\n', ' ').trim();
        return trimmed.length() > 80 ? trimmed.substring(0, 80) : trimmed;
    }

    private static String escape(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    @PreDestroy
    public void stop() { workers.shutdown(); }
}
