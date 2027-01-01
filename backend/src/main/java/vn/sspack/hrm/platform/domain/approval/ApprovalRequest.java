package vn.sspack.hrm.platform.domain.approval;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import vn.sspack.hrm.platform.application.approval.ApprovalGateway.Decision;
import vn.sspack.hrm.platform.application.approval.ApprovalRequestType;

/**
 * Một phiếu duyệt đang chạy hoặc đã xong (PLT-06).
 *
 * <p>Quy tắc:
 * <ul>
 *   <li>Lúc gửi, phiếu chụp lại các cấp của luồng vào {@code steps} và từ đó chỉ dùng bản chụp: HR đổi cấu hình
 *       hay tắt luồng không ảnh hưởng phiếu đã gửi.</li>
 *   <li>Người duyệt của một cấp được tìm và chốt khi cấp đó bắt đầu, không phải lúc gửi. Người gửi không bao giờ
 *       là người duyệt của chính mình.</li>
 *   <li>Cấp không có ai duyệt thì bỏ qua, ở mọi lần chuyển cấp. Không cấp nào có ai ngay lúc gửi thì không gửi
 *       được; các cấp còn lại đều rỗng sau khi đã có cấp duyệt thì phiếu được duyệt.</li>
 *   <li>Một người duyệt là đủ cho cả cấp; một lần từ chối (bắt buộc có lý do) kết thúc phiếu.</li>
 * </ul>
 */
@Entity
@Table(name = "approval_requests")
public class ApprovalRequest {

    public static final int COMMENT_MAX = 1000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    @Column(name = "workflow_id", nullable = false, updatable = false)
    private Long workflowId;

    @Enumerated(EnumType.STRING)
    @Column(name = "request_type", nullable = false, length = 40, updatable = false)
    private ApprovalRequestType requestType;

    @Column(name = "reference_id", nullable = false, updatable = false)
    private Long referenceId;

    @Column(name = "requester_id", nullable = false, updatable = false)
    private Long requesterId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, updatable = false)
    private List<ApprovalStep> steps;

    @Column(name = "current_step", nullable = false)
    private short currentStep;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ApprovalStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    @ElementCollection
    @CollectionTable(name = "approval_request_approvers", joinColumns = @JoinColumn(name = "approval_request_id"))
    private Set<RequestApprover> approvers = new HashSet<>();

    @ElementCollection
    @CollectionTable(name = "approval_actions", joinColumns = @JoinColumn(name = "approval_request_id"))
    @MapKeyColumn(name = "step_order")
    private Map<Short, ApprovalAction> actions = new HashMap<>();

    protected ApprovalRequest() {
    }

    /** Gửi đơn vào luồng và bắt đầu cấp đầu tiên có người duyệt. */
    public static ApprovalRequest submit(ApprovalWorkflow workflow, long referenceId, long requesterId,
                                         StepApprovers approvers, OffsetDateTime now) {
        if (!workflow.isActive()) {
            throw ApprovalRuleException.workflowInactive();
        }
        ApprovalRequest request = new ApprovalRequest();
        request.companyId = workflow.getCompanyId();
        request.workflowId = workflow.getId();
        request.requestType = workflow.getRequestType();
        request.referenceId = referenceId;
        request.requesterId = requesterId;
        request.steps = workflow.orderedSteps();
        request.status = ApprovalStatus.PENDING;
        request.createdAt = now;
        if (!request.startFirstStaffedStep(1, approvers)) {
            throw ApprovalRuleException.noApprover();
        }
        return request;
    }

    /**
     * Ghi quyết định của cấp hiện tại rồi chuyển cấp hoặc kết thúc; đọc {@link #getStatus()} để biết kết quả.
     *
     * @param expectedStep  cấp mà người duyệt đang thấy; khác cấp hiện tại thì từ chối
     * @param nextApprovers chỉ được hỏi khi duyệt và còn cấp sau
     */
    public void decide(long userId, int expectedStep, Decision decision, String comment,
                       StepApprovers nextApprovers, OffsetDateTime now) {
        Objects.requireNonNull(decision);
        ensurePending();
        if (expectedStep != currentStep) {
            throw ApprovalRuleException.stepChanged();
        }
        if (!approversOf(currentStep).contains(userId)) {
            throw ApprovalRuleException.notApprover();
        }
        String note = comment == null || comment.isBlank() ? null : comment.trim();
        if (decision == Decision.REJECT && note == null) {
            throw ApprovalRuleException.commentRequired();
        }
        if (note != null && note.length() > COMMENT_MAX) {
            throw ApprovalRuleException.commentTooLong(COMMENT_MAX);
        }
        actions.put(currentStep, new ApprovalAction(userId, decision, note, now));
        if (decision == Decision.REJECT) {
            complete(ApprovalStatus.REJECTED, now);
        } else if (!startFirstStaffedStep(currentStep + 1, nextApprovers)) {
            complete(ApprovalStatus.APPROVED, now);
        }
    }

    /** Người gửi rút đơn khi đang chờ duyệt. */
    public void cancel(long userId, OffsetDateTime now) {
        if (requesterId != userId) {
            throw ApprovalRuleException.notRequester();
        }
        ensurePending();
        complete(ApprovalStatus.CANCELLED, now);
    }

    /** Tài khoản đã chốt của một cấp, sắp xếp ổn định; rỗng nếu cấp chưa bắt đầu hoặc bị bỏ qua. */
    public Set<Long> approversOf(int step) {
        Set<Long> users = new TreeSet<>();
        approvers.stream().filter(a -> a.stepOrder() == step).forEach(a -> users.add(a.userId()));
        return users;
    }

    public Optional<ApprovalAction> actionOf(int step) {
        return Optional.ofNullable(actions.get((short) step));
    }

    /**
     * Các cấp đáng hiện trong tiến trình: cấp đã bắt đầu, cộng các cấp phía sau khi đơn còn chờ. Cấp bị bỏ qua và
     * cấp không bao giờ tới lượt (đơn đã xong) không có trong danh sách.
     */
    public List<Integer> relevantSteps() {
        return IntStream.rangeClosed(1, steps.size())
                .filter(step -> !approversOf(step).isEmpty()
                        || status == ApprovalStatus.PENDING && step > currentStep)
                .boxed().toList();
    }

    public boolean isPending() {
        return status == ApprovalStatus.PENDING;
    }

    private boolean startFirstStaffedStep(int from, StepApprovers resolver) {
        for (int step = from; step <= steps.size(); step++) {
            Set<Long> users = new HashSet<>(resolver.of(steps.get(step - 1)));
            users.remove(requesterId);
            if (!users.isEmpty()) {
                currentStep = (short) step;
                users.forEach(user -> approvers.add(new RequestApprover(currentStep, user)));
                return true;
            }
        }
        return false;
    }

    private void ensurePending() {
        if (!isPending()) {
            throw ApprovalRuleException.alreadyDecided();
        }
    }

    private void complete(ApprovalStatus result, OffsetDateTime now) {
        status = result;
        completedAt = now;
    }

    public Long getId() {
        return id;
    }

    public Long getCompanyId() {
        return companyId;
    }

    public ApprovalRequestType getRequestType() {
        return requestType;
    }

    public Long getReferenceId() {
        return referenceId;
    }

    public Long getRequesterId() {
        return requesterId;
    }

    public int totalSteps() {
        return steps.size();
    }

    public int getCurrentStep() {
        return currentStep;
    }

    public ApprovalStatus getStatus() {
        return status;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getCompletedAt() {
        return completedAt;
    }
}
