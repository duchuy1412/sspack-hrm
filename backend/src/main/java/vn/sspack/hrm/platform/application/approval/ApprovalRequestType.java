package vn.sspack.hrm.platform.application.approval;

/** Loại đơn đi qua luồng phê duyệt; tên hằng lưu ở cột {@code approval_workflows.request_type}. */
public enum ApprovalRequestType {
    LEAVE,
    LEAVE_CANCEL,
    ATTENDANCE_ADJUST,
    PROFILE_CHANGE,
    REQUISITION
}
