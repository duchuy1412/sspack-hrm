package vn.sspack.hrm.platform.domain.approval;

import java.time.OffsetDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

import vn.sspack.hrm.platform.application.approval.ApprovalGateway.Decision;

/** Quyết định của một cấp (bảng {@code approval_actions}); mỗi cấp chỉ có một. */
@Embeddable
public record ApprovalAction(
        @Column(name = "approver_id", nullable = false) Long approverId,
        @Enumerated(EnumType.STRING) @Column(nullable = false, length = 10) Decision decision,
        @Column(length = 1000) String comment,
        @Column(name = "acted_at", nullable = false) OffsetDateTime actedAt) {
}
