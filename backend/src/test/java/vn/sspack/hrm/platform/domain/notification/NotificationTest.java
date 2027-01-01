package vn.sspack.hrm.platform.domain.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.OffsetDateTime;

import org.junit.jupiter.api.Test;

class NotificationTest {

    static final OffsetDateTime NOW = OffsetDateTime.parse("2026-11-09T08:00:00+07:00");

    @Test
    void emailIsOnlyRequestedExplicitly() {
        Notification n = create("Có đơn chờ duyệt");
        assertThat(n.getEmailStatus()).isEqualTo(EmailStatus.SKIPPED);
        assertThat(n.getEmailNextAttemptAt()).isNull();

        n.requestEmail(Duration.ofMinutes(2));
        assertThat(n.getEmailStatus()).isEqualTo(EmailStatus.PENDING);
        assertThat(n.getEmailNextAttemptAt()).isEqualTo(NOW.plusMinutes(2));
    }

    @Test
    void readingTwiceKeepsFirstReadTime() {
        Notification n = create("Có đơn chờ duyệt");
        n.markRead(NOW.plusMinutes(1));
        n.markRead(NOW.plusMinutes(9));
        assertThat(n.getReadAt()).isEqualTo(NOW.plusMinutes(1));
    }

    @Test
    void titleBecomesSingleLineSoItCannotInjectMailHeaders() {
        assertThat(create(" Đơn nghỉ\r\nBcc: ai-do@example.com ").getTitle())
                .isEqualTo("Đơn nghỉ Bcc: ai-do@example.com");
    }

    @Test
    void longTitleIsShortenedWithoutSplittingACharacter() {
        assertThat(create("a".repeat(255)).getTitle()).hasSize(255).doesNotContain("…");
        assertThat(create("a".repeat(300)).getTitle()).hasSize(255).endsWith("a…");
        assertThat(create("a".repeat(253) + "😀".repeat(5)).getTitle()).isEqualTo("a".repeat(253) + "…");
    }

    private static Notification create(String title) {
        return Notification.create(7, "LEAVE_PENDING", title, "Nội dung", "/approvals", NOW);
    }
}
