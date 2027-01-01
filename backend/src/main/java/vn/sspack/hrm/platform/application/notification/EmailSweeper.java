package vn.sspack.hrm.platform.application.notification;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import vn.sspack.hrm.platform.infrastructure.persistence.NotificationEmailJdbcRepository;

/**
 * Job quét: đưa lại vào hàng đợi những email tới hạn mà chưa gửi (Kafka chết, SMTP lỗi, ứng dụng tắt giữa chừng).
 * Số lần gửi SMTP có giới hạn theo {@code retry-delays}; thời gian Kafka không chạy không tính vào số lần đó.
 */
@Component
@ConditionalOnProperty("hrm.notification.email.enabled")
public class EmailSweeper {

    private static final Logger log = LoggerFactory.getLogger(EmailSweeper.class);

    private final NotificationEmailJdbcRepository repository;
    private final EmailQueue queue;
    private final NotificationEmailProperties properties;
    private final Clock clock;

    public EmailSweeper(NotificationEmailJdbcRepository repository, EmailQueue queue,
                        NotificationEmailProperties properties, Clock clock) {
        this.repository = repository;
        this.queue = queue;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${hrm.notification.email.sweep-interval}",
            initialDelayString = "${hrm.notification.email.sweep-interval}")
    public void sweep() {
        OffsetDateTime now = OffsetDateTime.now(clock);
        for (long id : repository.releaseExpired(now, properties.retryPolicy().maxAttempts())) {
            log.warn("Gửi email thông báo {} bị gián đoạn và đã hết lượt thử", id);
        }
        List<Long> due = repository.takeDue(now, now.plus(properties.requeueAfter()), properties.sweepBatchSize());
        for (long id : due) {
            if (!queue.enqueue(id)) {
                // Kafka không nhận: dừng, phần còn lại chờ lượt quét sau khi quá requeue-after
                return;
            }
        }
    }
}
