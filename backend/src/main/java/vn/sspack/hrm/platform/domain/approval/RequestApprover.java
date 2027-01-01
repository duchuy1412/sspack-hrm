package vn.sspack.hrm.platform.domain.approval;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** Một người duyệt đã chốt của một cấp (bảng {@code approval_request_approvers}). */
@Embeddable
public record RequestApprover(
        @Column(name = "step_order", nullable = false) Short stepOrder,
        @Column(name = "user_id", nullable = false) Long userId) {
}
