package vn.sspack.hrm.platform.application.approval;

import java.util.Set;

/**
 * Một cấp duyệt bắt đầu chờ. Phát đồng bộ trong transaction của bộ máy phê duyệt; module nghiệp vụ nghe bằng
 * {@code @EventListener} và lọc theo {@code type}.
 */
public record ApprovalStepStarted(long companyId, ApprovalRequestType type, long referenceId,
                                  long requesterUserId, int step, Set<Long> approverUserIds) {

    public ApprovalStepStarted {
        approverUserIds = Set.copyOf(approverUserIds);
        if (approverUserIds.isEmpty()) {
            throw new IllegalArgumentException("Cấp duyệt phải có ít nhất một người duyệt");
        }
    }
}
