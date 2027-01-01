package vn.sspack.hrm.platform.application.approval;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import vn.sspack.hrm.shared.api.RequestActor;

/**
 * Điểm vào công khai của bộ máy phê duyệt (PLT-06) cho module có đơn cần duyệt. Module nghiệp vụ giữ trạng thái
 * đơn của mình và cập nhật khi nhận {@link ApprovalStepStarted}, {@link ApprovalCompleted}.
 */
public interface ApprovalGateway {

    enum Decision { APPROVE, REJECT }

    /** Đơn đang chờ đúng người này duyệt. */
    record PendingApproval(long approvalRequestId, ApprovalRequestType type, long referenceId,
                           long requesterUserId, int currentStep, int totalSteps, OffsetDateTime createdAt) {
    }

    /** Một cấp duyệt của đơn; {@code decision} null khi chưa quyết định. */
    record StepProgress(int step, List<Long> approverUserIds, Decision decision, Long decidedByUserId,
                        String comment, OffsetDateTime decidedAt) {
    }

    /**
     * Gửi đơn vào luồng đang bật của loại đơn. Chạy trong transaction của nơi gọi (MANDATORY).
     * Cấp không tìm được người duyệt thì bỏ qua; không cấp nào có người duyệt thì ném ApiException 422
     * {@code APPROVAL_NO_APPROVER}. Phát {@link ApprovalStepStarted} cho cấp đầu tiên.
     *
     * @return mã approval_requests
     */
    long submit(RequestActor requester, ApprovalRequestType type, long referenceId);

    /**
     * Duyệt hoặc từ chối cấp {@code expectedStep}, là cấp người duyệt đang nhìn thấy trên màn hình. Đơn đã sang cấp
     * khác: 409 {@code APPROVAL_STEP_CHANGED}, nhờ vậy bấm đúp không duyệt luôn hai cấp. Người gọi phải là người duyệt của cấp đó (403 {@code APPROVAL_NOT_APPROVER});
     * đơn đã xong: 409 {@code APPROVAL_ALREADY_DECIDED}; từ chối thiếu lý do: 422 {@code APPROVAL_COMMENT_REQUIRED}.
     * Phát {@link ApprovalStepStarted} (còn cấp sau) hoặc {@link ApprovalCompleted}.
     */
    void decide(RequestActor approver, ApprovalRequestType type, long referenceId, int expectedStep, Decision decision,
                String comment);

    /** Người gửi rút đơn khi đang chờ duyệt (transaction MANDATORY). Không phát sự kiện. */
    void cancel(RequestActor requester, ApprovalRequestType type, long referenceId);

    /** Các đơn đang chờ {@code approverUserId} duyệt ở cấp hiện tại, cũ nhất trước. */
    List<PendingApproval> pendingFor(long companyId, long approverUserId, ApprovalRequestType type);

    /** Tiến trình các cấp của một đơn, theo thứ tự cấp; rỗng nếu đơn chưa vào luồng. */
    Optional<List<StepProgress>> progress(long companyId, ApprovalRequestType type, long referenceId);
}
