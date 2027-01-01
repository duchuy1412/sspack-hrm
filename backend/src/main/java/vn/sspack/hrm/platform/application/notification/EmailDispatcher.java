package vn.sspack.hrm.platform.application.notification;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Sau khi nghiệp vụ commit, đưa email vào hàng đợi trên một luồng riêng: request không chờ Kafka. Hàng chờ trong
 * bộ nhớ có giới hạn; phần tràn hoặc còn lại khi tắt ứng dụng vẫn ở trạng thái PENDING nên job quét xử lý tiếp.
 */
@Component
@ConditionalOnProperty("hrm.notification.email.enabled")
class EmailDispatcher {

    private static final Logger log = LoggerFactory.getLogger(EmailDispatcher.class);
    private static final int CAPACITY = 1_000;

    private final EmailQueue queue;
    private final ThreadPoolExecutor executor;

    EmailDispatcher(EmailQueue queue) {
        this.queue = queue;
        this.executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(CAPACITY),
                Thread.ofPlatform().name("email-dispatch").daemon().factory(),
                (task, pool) -> log.warn("Hàng chờ gửi email đầy hoặc đang tắt; job quét sẽ gửi sau"));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onCreated(NotificationCreated event) {
        executor.execute(() -> queue.enqueue(event.notificationId()));
    }

    @PreDestroy
    void stop() {
        executor.shutdownNow();
    }
}
