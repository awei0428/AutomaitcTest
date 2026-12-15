package com.graduation.smartwebtest.notify;

import com.graduation.smartwebtest.api.ApiException;
import com.graduation.smartwebtest.auth.AuthContext;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/mail-settings")
public class MailSettingsController {
    private final MailSettingsService settings;
    private final ReportMailService mail;

    public MailSettingsController(MailSettingsService settings, ReportMailService mail) {
        this.settings = settings;
        this.mail = mail;
    }

    public record TestRequest(String email) {}

    @GetMapping
    public MailSettingsService.NotificationView view() { return settings.notificationView(); }

    @PutMapping("/notification")
    public MailSettingsService.NotificationView updateNotification(
        @RequestBody MailSettingsService.NotificationUpdate input) {
        return settings.updateNotification(input);
    }

    @GetMapping("/smtp")
    public MailSettingsService.SmtpView smtp() {
        AuthContext.admin();
        return settings.smtpView();
    }

    @PutMapping("/smtp")
    public MailSettingsService.SmtpView updateSmtp(@RequestBody MailSettingsService.SmtpUpdate input) {
        AuthContext.admin();
        return settings.updateSmtp(input);
    }

    @PostMapping("/test")
    public Map<String, Boolean> test(@RequestBody(required = false) TestRequest request) {
        AuthContext.admin();
        String email = request == null ? null : request.email();
        if (email == null || email.isBlank()) {
            email = settings.notificationView().notifyEmail();
            if (email.isBlank()) email = settings.adminEmail(AuthContext.current().workspaceId());
        }
        if (!MailSettingsService.validEmail(email))
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "请填写有效的测试收件邮箱");
        mail.sendTest(email.trim());
        return Map.of("sent", true);
    }
}
