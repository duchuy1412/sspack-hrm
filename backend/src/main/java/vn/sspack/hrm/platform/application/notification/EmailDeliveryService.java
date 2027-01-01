package vn.sspack.hrm.platform.application.notification;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import vn.sspack.hrm.platform.domain.notification.EmailRetryPolicy;
import vn.sspack.hrm.platform.infrastructure.persistence.NotificationEmailJdbcRepository;
import vn.sspack.hrm.platform.infrastructure.persistence.NotificationEmailJdbcRepository.ClaimedEmail;

/**
 * Gửi email của một thông báo. Idempotent theo id: chỉ bên giành được trạng thái PENDING → SENDING mới gửi, nên
 * sự kiện Kafka trùng bị bỏ qua. Gửi SMTP nằm ngoài transaction để không giữ kết nối CSDL.
 *
 * <p>Giới hạn đã biết: tiến trình chết đúng giữa lúc SMTP nhận thư và lúc ghi SENT thì email được gửi lại một
 * lần nữa (at-least-once); SMTP không có cách nào loại trừ trường hợp này.
 */
@Service
@ConditionalOnProperty("hrm.notification.email.enabled")
public class EmailDeliveryService {

    private static final Logger log = LoggerFactory.getLogger(EmailDeliveryService.class);

    private final NotificationEmailJdbcRepository repository;
    private final NotificationEmailRenderer renderer;
    private final MailGateway mail;
    private final EmailRetryPolicy retryPolicy;
    private final Duration lease;
    private final Clock clock;

    public EmailDeliveryService(NotificationEmailJdbcRepository repository, NotificationEmailRenderer renderer,
                                MailGateway mail, NotificationEmailProperties properties, Clock clock) {
        this.repository = repository;
        this.renderer = renderer;
        this.mail = mail;
        this.retryPolicy = properties.retryPolicy();
        this.lease = properties.lease();
        this.clock = clock;
    }

    public void deliver(long notificationId) {
        repository.claim(notificationId, now().plus(lease)).ifPresent(this::send);
    }

    private void send(ClaimedEmail email) {
        if (!email.recipientActive()) {
            repository.markSkipped(email.id(), email.attempt());
            return;
        }
        try {
            mail.send(renderer.render(email.recipient(), email.title(), email.body(), email.link()));
        } catch (RuntimeException e) {
            handleFailure(email, e);
            return;
        }
        repository.markSent(email.id(), email.attempt(), now());
    }

    /** Chỉ ghi id và loại lỗi: thông điệp của lỗi SMTP có thể chứa địa chỉ người nhận. */
    private void handleFailure(ClaimedEmail email, RuntimeException error) {
        Optional<Duration> delay = retryPolicy.delayAfter(email.attempt());
        if (delay.isPresent()) {
            repository.retryAt(email.id(), email.attempt(), now().plus(delay.get()));
            log.warn("Gửi email thông báo {} lỗi lần {}/{} ({}), thử lại sau {}", email.id(), email.attempt(),
                    retryPolicy.maxAttempts(), error.getClass().getSimpleName(), delay.get());
        } else {
            repository.markFailed(email.id(), email.attempt());
            log.warn("Gửi email thông báo {} thất bại sau {} lần ({}), không thử nữa", email.id(),
                    email.attempt(), error.getClass().getSimpleName());
        }
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}
