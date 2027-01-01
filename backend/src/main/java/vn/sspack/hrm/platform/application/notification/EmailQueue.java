package vn.sspack.hrm.platform.application.notification;

/** Hàng đợi gửi email. Chỉ chứa id thông báo; nội dung và người nhận đọc từ CSDL lúc gửi. */
public interface EmailQueue {

    /**
     * Đưa vào hàng đợi, chờ có giới hạn thời gian. Chỉ gọi từ luồng nền.
     *
     * @return {@code false} nếu không đưa vào được (đã ghi log cảnh báo); job quét sẽ thử lại
     */
    boolean enqueue(long notificationId);
}
