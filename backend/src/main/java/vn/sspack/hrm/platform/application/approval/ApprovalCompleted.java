package vn.sspack.hrm.platform.application.approval;

/**
 * Đơn đã có kết quả cuối. Phát đồng bộ trong cùng transaction với quyết định, nên module nghiệp vụ đổi trạng thái
 * đơn và quỹ phép nguyên tử với việc duyệt.
 *
 * @param comment lý do, luôn có khi bị từ chối
 */
public record ApprovalCompleted(long companyId, ApprovalRequestType type, long referenceId, long requesterUserId,
                                boolean approved, long decidedByUserId, String comment) {

    public ApprovalCompleted {
        if (!approved && (comment == null || comment.isBlank())) {
            throw new IllegalArgumentException("Từ chối phải có lý do");
        }
    }
}
