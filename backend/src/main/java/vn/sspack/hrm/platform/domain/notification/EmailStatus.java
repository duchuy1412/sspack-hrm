package vn.sspack.hrm.platform.domain.notification;

/** Trạng thái gửi email của một thông báo (cột {@code notifications.email_status}). */
public enum EmailStatus {
    /** Chờ gửi lần đầu hoặc chờ thử lại. */
    PENDING,
    /** Một consumer đang giữ và gửi. */
    SENDING,
    /** Máy chủ SMTP đã nhận. */
    SENT,
    /** Đã thử đủ số lần cho phép mà không gửi được. */
    FAILED,
    /** Không gửi: chức năng email đang tắt hoặc tài khoản nhận không còn hoạt động. */
    SKIPPED
}
