package vn.sspack.hrm.platform.api.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import vn.sspack.hrm.platform.application.notification.EmailSweeper;
import vn.sspack.hrm.platform.application.notification.NotificationSender;
import vn.sspack.hrm.platform.application.notification.NotificationSender.Message;
import vn.sspack.hrm.platform.application.notification.NotificationType;
import vn.sspack.hrm.support.IntegrationTest;
import vn.sspack.hrm.support.MutableClock;
import vn.sspack.hrm.support.TestUsers;

/** PLT-05 qua HTTP thật: hộp thông báo của chính mình; email tắt nên không cần Kafka hay SMTP. */
@IntegrationTest
@Import(NotificationFixtures.class)
class NotificationIT {

    static final String URL = "/api/v1/notifications";

    @Autowired
    MockMvc mvc;

    @Autowired
    TestUsers testUsers;

    @Autowired
    MutableClock clock;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    NotificationSender sender;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    NotificationFixtures fixtures;

    @Autowired
    ApplicationContext context;

    TestUsers.Created user;
    String token;

    @BeforeEach
    void setUp() throws Exception {
        user = testUsers.create("EMPLOYEE");
        token = login(user);
        clock.setInstant(Instant.parse("2026-11-09T01:00:00Z"));
    }

    @Test
    @DisplayName("Chưa đăng nhập: 401; tài khoản không có vai trò nào vẫn đọc được thông báo của mình")
    void onlyRequiresAuthentication() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
        mvc.perform(get(URL + "/unread-count")).andExpect(status().isUnauthorized());
        mvc.perform(put(URL + "/1/read")).andExpect(status().isUnauthorized());
        mvc.perform(put(URL + "/read-all")).andExpect(status().isUnauthorized());

        token = login(testUsers.create());
        authed(get(URL)).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    @DisplayName("Danh sách mới nhất trước, lọc chưa đọc, phân trang, đếm chưa đọc")
    void listsOwnNotifications() throws Exception {
        long first = fixtures.send(user, "Thứ nhất");
        clock.advance(Duration.ofMinutes(1));
        fixtures.send(user, "Thứ hai");
        clock.advance(Duration.ofMinutes(1));
        fixtures.send(user, "Thứ ba");
        fixtures.send(testUsers.create("EMPLOYEE"), "Của người khác");

        authed(put(URL + "/" + first + "/read")).andExpect(status().isNoContent());

        authed(get(URL).param("size", "2").param("sort", "khongCo,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].title").value("Thứ ba"))
                .andExpect(jsonPath("$.content[0].type").value("LEAVE_PENDING"))
                .andExpect(jsonPath("$.content[0].link").value("/approvals"))
                .andExpect(jsonPath("$.content[0].createdAt").value("2026-11-09T08:02:00+07:00"))
                .andExpect(jsonPath("$.content[0].emailStatus").doesNotExist());
        authed(get(URL).param("page", "1").param("size", "2"))
                .andExpect(jsonPath("$.content[0].title").value("Thứ nhất"))
                .andExpect(jsonPath("$.content[0].readAt").value("2026-11-09T08:02:00+07:00"));
        authed(get(URL).param("unread", "true")).andExpect(jsonPath("$.totalElements").value(2));
        authed(get(URL).param("unread", "")).andExpect(jsonPath("$.totalElements").value(3));
        authed(get(URL + "/unread-count")).andExpect(jsonPath("$.count").value(2));
    }

    @Test
    @DisplayName("Thông báo của người khác hoặc không tồn tại: 404, không bị đổi")
    void otherUsersNotificationIsNotFound() throws Exception {
        long foreign = fixtures.send(testUsers.create("EMPLOYEE"), "Của người khác");

        for (long id : new long[] {foreign, Long.MAX_VALUE}) {
            authed(put(URL + "/" + id + "/read"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOTIFICATION_NOT_FOUND"));
        }
        assertThat(unreadInDb(foreign)).isTrue();
    }

    @Test
    @DisplayName("Đọc tất cả chỉ tác động thông báo của mình; đọc lại một thông báo giữ thời điểm đầu")
    void marksRead() throws Exception {
        long mine = fixtures.send(user, "A");
        fixtures.send(user, "B");
        long foreign = fixtures.send(testUsers.create("EMPLOYEE"), "C");

        authed(put(URL + "/read-all")).andExpect(status().isNoContent());
        authed(get(URL + "/unread-count")).andExpect(jsonPath("$.count").value(0));
        assertThat(unreadInDb(foreign)).isTrue();

        clock.advance(Duration.ofHours(1));
        authed(put(URL + "/" + mine + "/read")).andExpect(status().isNoContent());
        authed(get(URL)).andExpect(jsonPath("$.content[1].readAt").value("2026-11-09T08:00:00+07:00"));
    }

    @Test
    @DisplayName("Gửi ngoài transaction bị từ chối; nghiệp vụ rollback thì không có thông báo")
    void joinsCallersTransaction() {
        Message message = fixtures.message(user, "Không được lưu");

        assertThatThrownBy(() -> sender.send(message)).isInstanceOf(IllegalTransactionStateException.class);
        tx.executeWithoutResult(s -> {
            sender.send(message);
            s.setRollbackOnly();
        });

        assertThat(count(user)).isZero();
    }

    @Test
    @DisplayName("Người nhận phải thuộc đúng công ty")
    void rejectsRecipientOfAnotherCompany() {
        Message message = new Message(fixtures.companyId() + 999, user.id(), NotificationType.LEAVE_APPROVED,
                "Sai công ty", null, null);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> tx.executeWithoutResult(s -> sender.send(message)));
        assertThat(count(user)).isZero();
    }

    @Test
    @DisplayName("Email tắt: thông báo ở trạng thái SKIPPED, không có consumer Kafka hay job quét")
    void emailDisabledNeedsNoKafka() {
        long id = fixtures.send(user, "Chỉ trong ứng dụng");

        assertThat(fixtures.emailState(id).status()).isEqualTo("SKIPPED");
        assertThat(context.getBeansOfType(EmailSweeper.class)).isEmpty();
        assertThat(context.getBean(KafkaListenerEndpointRegistry.class).getListenerContainers()).isEmpty();
    }

    private boolean unreadInDb(long id) {
        return jdbc.sql("SELECT read_at IS NULL FROM hrm.notifications WHERE id = :id").param("id", id)
                .query(Boolean.class).single();
    }

    private long count(TestUsers.Created u) {
        return jdbc.sql("SELECT count(*) FROM hrm.notifications WHERE user_id = :u").param("u", u.id())
                .query(Long.class).single();
    }

    private ResultActions authed(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    /** Token được kiểm tra hạn theo giờ thật nên phải phát hành theo giờ thật. */
    private String login(TestUsers.Created u) throws Exception {
        clock.setInstant(Instant.now());
        return JsonPath.read(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
                        {"email": "%s", "password": "%s"}
                        """.formatted(u.email(), TestUsers.PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
    }
}
