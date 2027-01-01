package vn.sspack.hrm.platform.domain.approval;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

/** Ánh xạ một dòng {@code approval_workflow_steps} của {@link ApprovalWorkflow}. */
@Embeddable
record ConfiguredStep(
        @Enumerated(EnumType.STRING) @Column(name = "approver_type", nullable = false, length = 30) ApproverType type,
        @Column(name = "approver_role_id") Long roleId,
        @Column(name = "approver_user_id") Long userId) {

    static ConfiguredStep of(ApprovalStep step) {
        return new ConfiguredStep(step.type(), step.roleId(), step.userId());
    }

    ApprovalStep toStep() {
        return new ApprovalStep(type, roleId, userId);
    }
}
