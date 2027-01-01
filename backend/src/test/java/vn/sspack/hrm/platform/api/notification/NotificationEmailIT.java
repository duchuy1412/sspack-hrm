package vn.sspack.hrm.platform.api.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.kafka.KafkaContainer;

import vn.sspack.hrm.platform.api.notification.NotificationFixtures.EmailState;
import vn.sspack.hrm.platform.application.notification.EmailDeliveryService;
import vn.sspack.hrm.platform.application.notification.EmailQueue;
import vn.sspack.hrm.platform.application.notification.EmailSweeper;
import vn.sspack.hrm.support.IntegrationTest;
import vn.sspack.hrm.support.MutableClock;
import vn.sspack.hrm.support.TestUsers;

/** PLT-05: đường đi thật của email qua Kafka và SMTP (Mailpit), cùng image với docker compose. */
@IntegrationTest
@TestPropertySource(properties = {
        "hrm.notification.email.enabled=true",
        "hrm.notification.email.sweep-interval=1h",
        "hrm.app.base-url=https://hrm.example.com"
})
@Import({NotificationFixtures.class, NotificationEmailIT.Containers.class})
@DirtiesContext
class NotificationEmailIT {

    @TestConfiguration(proxyBeanMethods = false)
    static class Containers {

        @Bean
        @ServiceConnection
        KafkaContainer kafka() {
            return new KafkaContainer("apache/kafka:4.3.2");
        }

        @Bean
        GenericContainer<?> mailpit() {
            return new GenericContainer<>("axllent/mailpit:v1.33")
                    .withExposedPorts(1025, 8025)
                    .waitingFor(Wait.forHttp("/readyz").forPort(8025));
        }

        @Bean
        DynamicPropertyRegistrar mailProperties(GenericContainer<?> mailpit) {
            return registry -> {
                registry.add("spring.mail.host", mailpit::getHost);
                registry.add("spring.mail.port", () -> mailpit.getMappedPort(1025));
            };
        }
    }

    @Autowired
    TestUsers testUsers;

    @Autowired
    NotificationFixtures fixtures;

    @Autowired
    GenericContainer<?> mailpit;

    @Autowired
    EmailQueue queue;

    @Autowired
    EmailDeliveryService delivery;

    @Autowired
    EmailSweeper sweeper;

    @Autowired
    KafkaTemplate<String, String> kafka;

    @Autowired
    MutableClock clock;

    @Autowired
    JdbcClient jdbc;

    @Test
    @DisplayName("Sau commit: email tiếng Việt tới đúng người, HTML đã escape, link tuyệt đối")
    void sendsEmailAfterCommit() {
        TestUsers.Created user = testUsers.create("EMPLOYEE");

        long id = fixtures.send(user, "Có đơn nghỉ chờ duyệt");
        awaitStatus(id, "SENT");

        JsonNode inbox = inbox(user);
        assertThat(inbox).hasSize(1);
        JsonNode mail = mailpitApi("/api/v1/message/" + inbox.get(0).get("ID").asText());
        assertThat(mail.get("Subject").asText()).isEqualTo("Có đơn nghỉ chờ duyệt");
        assertThat(mail.get("From").get("Name").asText()).isEqualTo("SS Pack HRM");
        assertThat(mail.get("Text").asText())
                .contains("Phạm Văn Đức xin nghỉ <2> ngày").contains("https://hrm.example.com/approvals");
        assertThat(mail.get("HTML").asText())
                .contains("Phạm Văn Đức xin nghỉ &lt;2&gt; ngày")
                .contains("href=\"https://hrm.example.com/approvals\"");
        assertThat(fixtures.emailState(id)).isEqualTo(new EmailState("SENT", 1));
    }

    @Test
    @DisplayName("Sự kiện trùng, gửi đồng thời, bản ghi hỏng: vẫn chỉ một email")
    void duplicateEventsSendOnce() throws Exception {
        TestUsers.Created user = testUsers.create("EMPLOYEE");
        long id = fixtures.send(user, "Chỉ một lần");
        try (ExecutorService pool = Executors.newFixedThreadPool(6)) {
            List<Callable<Void>> calls = IntStream.range(0, 6).<Callable<Void>>mapToObj(i -> () -> {
                delivery.deliver(id);
                return null;
            }).toList();
            for (var result : pool.invokeAll(calls)) {
                result.get();
            }
        }
        assertThat(queue.enqueue(id)).isTrue();
        assertThat(queue.enqueue(id)).isTrue();
        kafka.send("hrm.notification.email", String.valueOf(id), "khong-phai-so").get();
        // Cùng khóa nên cùng partition: khi bản ghi cuối được xử lý thì các bản trùng đã được xử lý
        TestUsers.Created last = testUsers.create("EMPLOYEE");
        long lastId = pendingWithoutEvent(last);
        kafka.send("hrm.notification.email", String.valueOf(id), String.valueOf(lastId)).get();
        awaitStatus(lastId, "SENT");

        assertThat(inbox(user)).hasSize(1);
        assertThat(fixtures.emailState(id)).isEqualTo(new EmailState("SENT", 1));
    }

    @Test
    @DisplayName("Sự kiện thất lạc: job quét đưa lại khi tới hạn và email vẫn tới")
    void sweeperResendsLostEvents() {
        TestUsers.Created user = testUsers.create("EMPLOYEE");
        long id = pendingWithoutEvent(user);

        sweeper.sweep();
        assertThat(fixtures.emailState(id)).as("chưa tới hạn").isEqualTo(new EmailState("PENDING", 0));

        clock.advance(Duration.ofMinutes(3));
        sweeper.sweep();
        awaitStatus(id, "SENT");
        assertThat(inbox(user)).hasSize(1);
    }

    @Test
    @DisplayName("Tài khoản đã vô hiệu hóa không nhận email")
    void skipsDisabledRecipient() {
        TestUsers.Created user = testUsers.create("EMPLOYEE");
        testUsers.setStatus(user.id(), "DISABLED");

        long id = fixtures.send(user, "Không gửi");

        awaitStatus(id, "SKIPPED");
        assertThat(inbox(user)).isEmpty();
    }

    /** Thông báo chờ gửi mà sự kiện Kafka không bao giờ được phát (như khi ứng dụng chết sau commit). */
    private long pendingWithoutEvent(TestUsers.Created user) {
        return jdbc.sql("""
                        INSERT INTO hrm.notifications (user_id, type, title, email_status, email_next_attempt_at)
                        VALUES (:user, 'LEAVE_PENDING', 'Thất lạc', 'PENDING', :due) RETURNING id
                        """)
                .param("user", user.id())
                .param("due", java.time.OffsetDateTime.now(clock).plusMinutes(2))
                .query(Long.class).single();
    }

    private void awaitStatus(long id, String status) {
        await().atMost(Duration.ofSeconds(30)).pollInterval(Duration.ofMillis(100))
                .untilAsserted(() -> assertThat(fixtures.emailState(id).status()).isEqualTo(status));
    }

    private JsonNode inbox(TestUsers.Created user) {
        return mailpitApi("/api/v1/search?query=to:" + user.email()).get("messages");
    }

    private JsonNode mailpitApi(String path) {
        return RestClient.create("http://" + mailpit.getHost() + ":" + mailpit.getMappedPort(8025))
                .get().uri(path).retrieve().body(JsonNode.class);
    }
}
