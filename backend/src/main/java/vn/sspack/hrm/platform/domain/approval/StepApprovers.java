package vn.sspack.hrm.platform.domain.approval;

import java.util.Set;

/** Tìm tài khoản duyệt được một cấp tại thời điểm cấp đó bắt đầu; rỗng nếu không có ai. */
@FunctionalInterface
public interface StepApprovers {

    Set<Long> of(ApprovalStep step);
}
