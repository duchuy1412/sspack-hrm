package vn.sspack.hrm.leave.domain;

import java.util.Set;

/** Trạng thái đơn nghỉ; tên hằng lưu ở cột {@code leave_requests.status}. */
public enum LeaveRequestStatus {
    DRAFT,
    PENDING,
    APPROVED,
    REJECTED,
    CANCELLED,
    CANCEL_PENDING;

    /** Các trạng thái chiếm ngày nghỉ, khớp điều kiện của ràng buộc {@code ex_leave_no_overlap}. */
    public static final Set<LeaveRequestStatus> OCCUPYING = Set.of(PENDING, APPROVED, CANCEL_PENDING);
}
