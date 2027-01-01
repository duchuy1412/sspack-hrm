package vn.sspack.hrm.platform.application.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import vn.sspack.hrm.platform.application.notification.NotificationSender.Message;

class NotificationMessageTest {

    @ParameterizedTest
    @ValueSource(strings = {"https://example.com/x", "//example.com", "approvals"})
    void linkMustStayInsideTheApp(String link) {
        assertThatIllegalArgumentException().isThrownBy(() -> message("Có đơn chờ duyệt", link));
    }

    @Test
    void acceptsInternalLinkOrNone() {
        assertThat(message("Có đơn chờ duyệt", "/approvals").link()).isEqualTo("/approvals");
        assertThat(message("Có đơn chờ duyệt", null).link()).isNull();
    }

    @Test
    void titleIsRequired() {
        assertThatIllegalArgumentException().isThrownBy(() -> message(" ", "/approvals"));
    }

    private static Message message(String title, String link) {
        return new Message(1, 2, NotificationType.LEAVE_PENDING, title, "Nội dung", link);
    }
}
