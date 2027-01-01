package vn.sspack.hrm.platform.api.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import vn.sspack.hrm.platform.api.notification.NotificationFixtures.EmailState;
import vn.sspack.hrm.platform.application.notification.EmailDeliveryService;
import vn.sspack.hrm.platform.application.notification.EmailQueue;
import vn.sspack.hrm.platform.application.notification.EmailSweeper;
import vn.sspack.hrm.support.IntegrationTest;
import vn.sspack.hrm.support.MutableClock;
import vn.sspack.hrm.support.TestUsers;

/** Kafka và SMTP đều không chạy (cổng 1 không ai nghe): nghiệp vụ không bị ảnh hưởng, email không mất. */
@IntegrationTest
@TestPropertySource(properties = {
        "hrm.notification.email.enabled=true",
        "hrm.notification.email.sweep-interval=1h",
        "spring.kafka.bootstrap-servers=localhost:1",
        "spring.mail.host=localhost",
        "spring.mail.port=1"
})
@Import(NotificationFixtures.class)
@ExtendWith(OutputCaptureExtension.class)
@DirtiesContext
class NotificationEmailOutageIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    TestUsers testUsers;

    @Autowired
    NotificationFixtures fixtures;

    @Autowired
    EmailQueue queue;

    @Autowired
    EmailDeliveryService delivery;

    @Autowired
    EmailSweeper sweeper;

    @Autowired
    MutableClock clock;

    @Autowired
    JdbcClient jdbc;

    @Test
    @DisplayName("Ứng dụng khởi động được và health vẫn UP")
    void healthStaysUp() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    @DisplayName("Nghiệp vụ commit ngay, không chờ Kafka; email ở lại PENDING và không tính lượt gửi")
    void kafkaOutageDoesNotSlowBusinessTransaction() {
        TestUsers.Created user = testUsers.create("EMPLOYEE");
        fixtures.send(user, "Làm nóng");

        long start = System.nanoTime();
        long id = fixtures.send(user, "Kafka đang tắt");
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

        // max.block.ms là 3 giây: nếu chờ Kafka trong request thì phải lâu hơn mốc này
        assertThat(elapsed).isLessThan(Duration.ofSeconds(2));
        assertThat(queue.enqueue(id)).isFalse();
        clock.advance(Duration.ofMinutes(3));
        sweeper.sweep();
        assertThat(fixtures.emailState(id)).isEqualTo(new EmailState("PENDING", 0));
    }

    @Test
    @DisplayName("SMTP lỗi: thử lại theo lịch rồi FAILED sau 5 lần; log không lộ người nhận và nội dung")
    void smtpOutageRetriesThenFails(CapturedOutput output) {
        TestUsers.Created user = testUsers.create("EMPLOYEE");
        long id = fixtures.send(user, "Tiêu đề bí mật");

        for (int attempt = 1; attempt <= 4; attempt++) {
            delivery.deliver(id);
            assertThat(fixtures.emailState(id)).isEqualTo(new EmailState("PENDING", attempt));
        }
        delivery.deliver(id);
        assertThat(fixtures.emailState(id)).isEqualTo(new EmailState("FAILED", 5));
        delivery.deliver(id);
        assertThat(fixtures.emailState(id)).isEqualTo(new EmailState("FAILED", 5));

        assertThat(output).contains("Gửi email thông báo " + id + " thất bại sau 5 lần")
                .doesNotContain(user.email()).doesNotContain("Tiêu đề bí mật");
    }

    @Test
    @DisplayName("Tiến trình chết khi đang giữ email: quá hạn thì về PENDING, hết lượt thì FAILED")
    void releasesExpiredLeases() {
        TestUsers.Created user = testUsers.create("EMPLOYEE");
        long retryable = stuck(user, 2);
        long exhausted = stuck(user, 5);

        sweeper.sweep();
        assertThat(fixtures.emailState(retryable).status()).as("còn hạn giữ").isEqualTo("SENDING");

        clock.advance(Duration.ofMinutes(6));
        sweeper.sweep();
        assertThat(fixtures.emailState(retryable)).isEqualTo(new EmailState("PENDING", 2));
        assertThat(fixtures.emailState(exhausted)).isEqualTo(new EmailState("FAILED", 5));
    }

    private long stuck(TestUsers.Created user, int attempts) {
        return jdbc.sql("""
                        INSERT INTO hrm.notifications
                            (user_id, type, title, email_status, email_attempts, email_next_attempt_at)
                        VALUES (:user, 'LEAVE_PENDING', 'Kẹt', 'SENDING', :attempts, :due) RETURNING id
                        """)
                .param("user", user.id())
                .param("attempts", attempts)
                .param("due", java.time.OffsetDateTime.now(clock).plusMinutes(5))
                .query(Long.class).single();
    }
}
