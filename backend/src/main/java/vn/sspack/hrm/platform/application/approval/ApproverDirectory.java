package vn.sspack.hrm.platform.application.approval;

import java.util.Optional;

/**
 * Cổng để bộ máy phê duyệt hỏi người duyệt theo cơ cấu tổ chức. Module {@code org} cài đặt, nhờ vậy
 * {@code platform} không phụ thuộc ngược vào {@code org}/{@code employee}. Mọi mã trả về là mã tài khoản.
 */
public interface ApproverDirectory {

    /** Quản lý trực tiếp (employees.manager_id) của người gửi; rỗng nếu chưa khai báo hoặc không có tài khoản. */
    Optional<Long> directManagerUserId(long companyId, long requesterUserId);

    /** Trưởng đơn vị theo quy tắc ORG-04 (leo cây, bỏ qua chính người gửi); rỗng nếu không có ai có tài khoản. */
    Optional<Long> departmentHeadUserId(long companyId, long requesterUserId);
}
