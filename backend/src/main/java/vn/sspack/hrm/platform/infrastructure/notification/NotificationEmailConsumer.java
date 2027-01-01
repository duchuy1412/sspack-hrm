package vn.sspack.hrm.platform.infrastructure.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import vn.sspack.hrm.platform.application.notification.EmailDeliveryService;

/** Nhận id thông báo từ Kafka và gửi email. Lỗi SMTP do {@link EmailDeliveryService} xếp lịch thử lại. */
@Component
@ConditionalOnProperty("hrm.notification.email.enabled")
class NotificationEmailConsumer {

    private static final Logger log = LoggerFactory.getLogger(NotificationEmailConsumer.class);

    private final EmailDeliveryService delivery;

    NotificationEmailConsumer(EmailDeliveryService delivery) {
        this.delivery = delivery;
    }

    @KafkaListener(topics = "${hrm.notification.email.topic}")
    void onMessage(String notificationId) {
        long id;
        try {
            id = Long.parseLong(notificationId);
        } catch (NumberFormatException e) {
            log.warn("Bỏ qua bản ghi sai định dạng trong topic email thông báo");
            return;
        }
        delivery.deliver(id);
    }
}
