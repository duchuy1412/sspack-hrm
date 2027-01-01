package vn.sspack.hrm.platform.domain.approval;

/** Cách tìm người duyệt của một cấp; tên hằng lưu ở cột {@code approval_workflow_steps.approver_type}. */
public enum ApproverType {
    /** Quản lý trực tiếp của người gửi; chưa có thì dùng trưởng đơn vị. */
    DIRECT_MANAGER,
    /** Trưởng đơn vị theo ORG-04. */
    DEPARTMENT_HEAD,
    /** Mọi tài khoản đang hoạt động có vai trò được chọn. */
    ROLE,
    /** Một tài khoản chỉ định. */
    USER
}
