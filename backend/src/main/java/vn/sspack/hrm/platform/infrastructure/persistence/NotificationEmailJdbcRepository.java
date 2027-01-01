package vn.sspack.hrm.platform.infrastructure.persistence;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Hàng đợi email trên bảng {@code notifications}. Mỗi bước chuyển trạng thái là một câu UPDATE có điều kiện
 * (tự commit), nên nhiều consumer hay sự kiện Kafka trùng cũng chỉ có một bên giành được quyền gửi.
 */
@Repository
public class NotificationEmailJdbcRepository {

    private final JdbcClient jdbc;

    public NotificationEmailJdbcRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Email đã giành được quyền gửi; {@code attempt} tính cả lần này, bắt đầu từ 1. */
    public record ClaimedEmail(long id, String recipient, boolean recipientActive, String title, String body,
                               String link, int attempt) {
    }

    /** PENDING → SENDING. Rỗng nếu thông báo không còn, đã gửi, hoặc đang được nơi khác gửi. */
    public Optional<ClaimedEmail> claim(long id, OffsetDateTime leaseUntil) {
        return jdbc.sql("""
                        UPDATE hrm.notifications n
                        SET email_status = 'SENDING', email_attempts = n.email_attempts + 1,
                            email_next_attempt_at = :leaseUntil
                        FROM hrm.users u
                        WHERE n.id = :id AND n.email_status = 'PENDING' AND u.id = n.user_id
                        RETURNING n.id, u.email AS recipient, u.status = 'ACTIVE' AS recipient_active,
                                  n.title, n.body, n.link, n.email_attempts AS attempt
                        """)
                .param("leaseUntil", leaseUntil)
                .param("id", id)
                .query(ClaimedEmail.class)
                .optional();
    }

    public void markSent(long id, int attempt, OffsetDateTime now) {
        finish(id, attempt, "SENT", null, now);
    }

    public void markFailed(long id, int attempt) {
        finish(id, attempt, "FAILED", null, null);
    }

    public void markSkipped(long id, int attempt) {
        finish(id, attempt, "SKIPPED", null, null);
    }

    /** Trả lại hàng đợi, thử lại từ {@code nextAttemptAt}. */
    public void retryAt(long id, int attempt, OffsetDateTime nextAttemptAt) {
        finish(id, attempt, "PENDING", nextAttemptAt, null);
    }

    /** {@code attempt} là thẻ sở hữu: consumer đã quá hạn giữ không ghi đè kết quả của lần gửi sau. */
    private void finish(long id, int attempt, String status, OffsetDateTime nextAttemptAt, OffsetDateTime sentAt) {
        jdbc.sql("""
                        UPDATE hrm.notifications
                        SET email_status = :status, email_next_attempt_at = CAST(:next AS timestamptz),
                            email_sent_at = CAST(:sentAt AS timestamptz)
                        WHERE id = :id AND email_status = 'SENDING' AND email_attempts = :attempt
                        """)
                .param("status", status)
                .param("next", nextAttemptAt)
                .param("sentAt", sentAt)
                .param("id", id)
                .param("attempt", attempt)
                .update();
    }

    /**
     * Email bị giữ quá hạn (tiến trình chết giữa chừng): còn lượt thì về PENDING, hết lượt thì FAILED.
     *
     * @return id các email vừa chuyển FAILED
     */
    public List<Long> releaseExpired(OffsetDateTime now, int maxAttempts) {
        List<Long> failed = jdbc.sql("""
                        UPDATE hrm.notifications SET email_status = 'FAILED', email_next_attempt_at = NULL
                        WHERE email_status = 'SENDING' AND email_next_attempt_at <= :now
                          AND email_attempts >= :maxAttempts
                        RETURNING id
                        """)
                .param("now", now)
                .param("maxAttempts", maxAttempts)
                .query(Long.class)
                .list();
        jdbc.sql("""
                        UPDATE hrm.notifications SET email_status = 'PENDING'
                        WHERE email_status = 'SENDING' AND email_next_attempt_at <= :now
                          AND email_attempts < :maxAttempts
                        """)
                .param("now", now)
                .param("maxAttempts", maxAttempts)
                .update();
        return failed;
    }

    /**
     * Lấy một lô email tới hạn để đưa vào Kafka, đồng thời lùi hạn tới {@code requeueAt} để lượt quét sau
     * (hoặc máy khác) không đưa trùng.
     */
    public List<Long> takeDue(OffsetDateTime now, OffsetDateTime requeueAt, int limit) {
        return jdbc.sql("""
                        UPDATE hrm.notifications SET email_next_attempt_at = :requeueAt
                        WHERE id IN (
                            SELECT id FROM hrm.notifications
                            WHERE email_status = 'PENDING' AND email_next_attempt_at <= :now
                            ORDER BY email_next_attempt_at, id
                            LIMIT :limit
                            FOR UPDATE SKIP LOCKED)
                        RETURNING id
                        """)
                .param("requeueAt", requeueAt)
                .param("now", now)
                .param("limit", limit)
                .query(Long.class)
                .list();
    }
}
