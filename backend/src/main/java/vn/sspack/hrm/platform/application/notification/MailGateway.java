package vn.sspack.hrm.platform.application.notification;

/** Gửi một email qua SMTP. */
public interface MailGateway {

    /** @throws RuntimeException khi máy chủ SMTP không nhận */
    void send(EmailContent email);

    record EmailContent(String to, String subject, String text, String html) {
    }
}
