package vn.sspack.hrm.platform.infrastructure.notification;

import java.io.UnsupportedEncodingException;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import vn.sspack.hrm.platform.application.notification.MailGateway;
import vn.sspack.hrm.platform.application.notification.NotificationEmailProperties;

/** Gửi email hai phần (text và HTML) qua máy chủ SMTP đã cấu hình; ở local là Mailpit. */
@Component
@ConditionalOnProperty("hrm.notification.email.enabled")
class SmtpMailGateway implements MailGateway {

    private static final String SENDER_NAME = "SS Pack HRM";

    private final JavaMailSender mailSender;
    private final String from;

    SmtpMailGateway(JavaMailSender mailSender, NotificationEmailProperties properties) {
        this.mailSender = mailSender;
        this.from = properties.from();
    }

    @Override
    public void send(EmailContent email) {
        MimeMessage message = mailSender.createMimeMessage();
        try {
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(from, SENDER_NAME);
            helper.setTo(email.to());
            helper.setSubject(email.subject());
            helper.setText(email.text(), email.html());
        } catch (MessagingException | UnsupportedEncodingException e) {
            throw new MailPreparationException(e);
        }
        mailSender.send(message);
    }
}
