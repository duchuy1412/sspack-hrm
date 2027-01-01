package vn.sspack.hrm.platform.application.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Hàng đợi bị treo không được làm chậm hay làm hỏng luồng nghiệp vụ. */
class EmailDispatcherTest {

    @Test
    @Timeout(10)
    void callerNeverWaitsForTheQueueEvenWhenFull() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch first = new CountDownLatch(1);
        List<Long> sent = new CopyOnWriteArrayList<>();
        EmailDispatcher dispatcher = new EmailDispatcher(id -> {
            first.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                return false;
            }
            sent.add(id);
            return true;
        });
        try {
            for (long id = 0; id < 1_200; id++) {
                dispatcher.onCreated(new NotificationCreated(id));
            }
            assertThat(first.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(sent).isEmpty();
        } finally {
            release.countDown();
            dispatcher.stop();
        }
        dispatcher.onCreated(new NotificationCreated(9_999)); // đã tắt: bỏ qua, không ném lỗi
    }
}
