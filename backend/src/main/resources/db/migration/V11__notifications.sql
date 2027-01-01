-- =====================================================================
-- V11: Thông báo trong ứng dụng và email (PLT-05)
--   * Trạng thái gửi email nằm ngay trên thông báo: Kafka hoặc SMTP hỏng thì email không mất,
--     job quét đưa lại vào hàng đợi, có giới hạn số lần gửi
--   * Index cho danh sách mới nhất trước của từng người
-- =====================================================================

-- PENDING: chờ gửi (lần đầu hoặc thử lại); SENDING: consumer đang giữ; SENT: SMTP đã nhận;
-- FAILED: hết số lần thử; SKIPPED: không gửi (tắt email, tài khoản không còn hoạt động)
ALTER TABLE notifications
    ADD COLUMN email_status          VARCHAR(10) NOT NULL DEFAULT 'SKIPPED'
        CHECK (email_status IN ('PENDING', 'SENDING', 'SENT', 'FAILED', 'SKIPPED')),
    ADD COLUMN email_attempts        SMALLINT    NOT NULL DEFAULT 0 CHECK (email_attempts >= 0),
    -- PENDING: thời điểm job quét được đưa lại; SENDING: hạn giữ của consumer
    ADD COLUMN email_next_attempt_at TIMESTAMPTZ,
    ADD COLUMN email_sent_at         TIMESTAMPTZ,
    ADD CONSTRAINT ck_notifications_email_due
        CHECK ((email_status IN ('PENDING', 'SENDING')) = (email_next_attempt_at IS NOT NULL));

CREATE INDEX idx_notifications_email_due ON notifications (email_next_attempt_at)
    WHERE email_status IN ('PENDING', 'SENDING');

CREATE INDEX idx_notifications_user_created ON notifications (user_id, created_at DESC, id DESC);
