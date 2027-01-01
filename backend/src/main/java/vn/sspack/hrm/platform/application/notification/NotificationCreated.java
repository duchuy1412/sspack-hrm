package vn.sspack.hrm.platform.application.notification;

/** Có thông báo mới cần gửi email; chỉ được xử lý sau khi transaction của nơi gọi commit. */
record NotificationCreated(long notificationId) {
}
