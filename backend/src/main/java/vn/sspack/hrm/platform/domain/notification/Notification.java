package vn.sspack.hrm.platform.domain.notification;

import java.time.Duration;
import java.time.OffsetDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Thông báo gửi cho một người dùng (bảng {@code notifications}, PLT-05). Trạng thái email sau khi tạo do
 * {@code NotificationEmailJdbcRepository} cập nhật bằng câu lệnh có điều kiện, không qua entity, nên các
 * cột đó không được entity ghi lại ({@code updatable = false}).
 */
@Entity
@Table(name = "notifications")
public class Notification {

    public static final int TITLE_MAX = 255;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(nullable = false, length = 50, updatable = false)
    private String type;

    @Column(nullable = false, length = TITLE_MAX, updatable = false)
    private String title;

    @Column(columnDefinition = "text", updatable = false)
    private String body;

    @Column(length = 500, updatable = false)
    private String link;

    @Column(name = "read_at")
    private OffsetDateTime readAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "email_status", nullable = false, length = 10, updatable = false)
    private EmailStatus emailStatus = EmailStatus.SKIPPED;

    @Column(name = "email_next_attempt_at", updatable = false)
    private OffsetDateTime emailNextAttemptAt;

    protected Notification() {
    }

    public static Notification create(long userId, String type, String title, String body, String link,
                                      OffsetDateTime now) {
        Notification n = new Notification();
        n.userId = userId;
        n.type = type;
        n.title = singleLine(title);
        n.body = body;
        n.link = link;
        n.createdAt = now;
        return n;
    }

    /** Cần gửi email; {@code requeueAfter} là lúc job quét coi lần đưa vào Kafka đầu tiên là thất lạc. */
    public void requestEmail(Duration requeueAfter) {
        emailStatus = EmailStatus.PENDING;
        emailNextAttemptAt = createdAt.plus(requeueAfter);
    }

    /** Đánh dấu đã đọc; đọc lại không đổi thời điểm đọc đầu tiên. */
    public void markRead(OffsetDateTime now) {
        if (readAt == null) {
            readAt = now;
        }
    }

    /** Tiêu đề cũng là tiêu đề email: gộp xuống dòng và cắt theo độ dài cột để không làm hỏng nghiệp vụ. */
    private static String singleLine(String value) {
        String text = value.replaceAll("[\\s\\p{Cntrl}]+", " ").strip();
        if (text.length() <= TITLE_MAX) {
            return text;
        }
        int end = TITLE_MAX - 1;
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end) + "…";
    }

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public String getType() {
        return type;
    }

    public String getTitle() {
        return title;
    }

    public String getBody() {
        return body;
    }

    public String getLink() {
        return link;
    }

    public OffsetDateTime getReadAt() {
        return readAt;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public EmailStatus getEmailStatus() {
        return emailStatus;
    }

    public OffsetDateTime getEmailNextAttemptAt() {
        return emailNextAttemptAt;
    }
}
