package vn.sspack.hrm.platform.infrastructure.notification;

import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.support.ProducerListener;
import org.springframework.stereotype.Component;

import vn.sspack.hrm.platform.application.notification.EmailQueue;
import vn.sspack.hrm.platform.application.notification.NotificationEmailProperties;

/** Đưa id thông báo cần gửi email lên Kafka. Topic do broker tự tạo ở local; môi trường khác tạo sẵn. */
@Component
@ConditionalOnProperty("hrm.notification.email.enabled")
class KafkaEmailQueue implements EmailQueue {

    private static final Logger log = LoggerFactory.getLogger(KafkaEmailQueue.class);
    /** Dài hơn delivery.timeout.ms một chút: producer tự báo lỗi trước khi hết giờ chờ ở đây. */
    private static final long WAIT_SECONDS = 10;

    private final KafkaTemplate<String, String> kafka;
    private final String topic;

    KafkaEmailQueue(ProducerFactory<String, String> producers, NotificationEmailProperties properties) {
        this.kafka = new KafkaTemplate<>(producers);
        // Mặc định ghi ERROR kèm stack trace cho mỗi bản ghi lỗi; ở đây đã có một dòng cảnh báo là đủ
        this.kafka.setProducerListener(new ProducerListener<>() { });
        this.topic = properties.topic();
    }

    @Override
    public boolean enqueue(long notificationId) {
        String id = Long.toString(notificationId);
        try {
            kafka.send(topic, id, id).get(WAIT_SECONDS, TimeUnit.SECONDS);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("Chưa đưa được email của thông báo {} vào Kafka ({}); job quét sẽ thử lại", id,
                    e.getClass().getSimpleName());
        }
        return false;
    }
}
