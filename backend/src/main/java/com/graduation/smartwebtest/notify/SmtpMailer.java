package com.graduation.smartwebtest.notify;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/** 使用工作空间 SMTP 配置发送 HTML 邮件的唯一实现，报告邮件与找回密码共用。 */
@Component
public class SmtpMailer {

    public void send(MailSettingsService.MailConfig config, List<String> to, List<String> cc,
                     String subject, String html, byte[] attachment, String attachmentName) {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(config.host());
        sender.setPort(config.port());
        sender.setDefaultEncoding(StandardCharsets.UTF_8.name());
        boolean auth = config.username() != null && !config.username().isBlank();
        if (auth) {
            sender.setUsername(config.username());
            sender.setPassword(config.password());
        }
        Properties properties = sender.getJavaMailProperties();
        properties.put("mail.transport.protocol", "smtp");
        properties.put("mail.smtp.auth", Boolean.toString(auth));
        properties.put("mail.smtp.starttls.enable", Boolean.toString("STARTTLS".equals(config.encryption())));
        properties.put("mail.smtp.ssl.enable", Boolean.toString("SSL".equals(config.encryption())));
        properties.put("mail.smtp.connectiontimeout", "10000");
        properties.put("mail.smtp.timeout", "20000");
        properties.put("mail.smtp.writetimeout", "20000");
        try {
            var message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(config.from());
            helper.setTo(to.toArray(String[]::new));
            if (cc != null && !cc.isEmpty()) helper.setCc(cc.toArray(String[]::new));
            helper.setSubject(subject);
            helper.setText(html, true);
            if (attachment != null && attachmentName != null)
                helper.addAttachment(attachmentName, new ByteArrayResource(attachment));
            sender.send(message);
        } catch (jakarta.mail.MessagingException error) {
            throw new IllegalStateException("邮件发送失败：" + error.getMessage(), error);
        }
    }
}
