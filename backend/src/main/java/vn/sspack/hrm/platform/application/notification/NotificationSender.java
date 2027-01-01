package vn.sspack.hrm.platform.application.notification;

/**
 * Điểm vào công khai để module khác gửi thông báo (PLT-05): lưu thông báo trong ứng dụng cùng transaction của nơi
 * gọi (MANDATORY), rồi sau khi commit mới gửi email qua Kafka. Lỗi gửi email không làm hỏng nghiệp vụ.
 */
public interface NotificationSender {

    /**
     * @param title tiêu đề tiếng Việt, đồng thời là tiêu đề email
     * @param link  đường dẫn trong ứng dụng, bắt đầu bằng "/" (vd {@code /approvals}); không chứa token duyệt
     */
    record Message(long companyId, long recipientUserId, NotificationType type, String title, String body,
                   String link) {

        public Message {
            if (title == null || title.isBlank()) {
                throw new IllegalArgumentException("Thông báo phải có tiêu đề");
            }
            if (link != null && (!link.startsWith("/") || link.startsWith("//"))) {
                throw new IllegalArgumentException("Link thông báo phải là đường dẫn trong ứng dụng: " + link);
            }
        }
    }

    void send(Message message);
}
