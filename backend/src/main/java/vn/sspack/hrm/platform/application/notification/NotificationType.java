package vn.sspack.hrm.platform.application.notification;

/** Loại thông báo, lưu ở cột {@code notifications.type}. */
public enum NotificationType {
    LEAVE_PENDING,
    LEAVE_APPROVED,
    LEAVE_REJECTED,
    CONTRACT_EXPIRING
}
