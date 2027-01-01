package vn.sspack.hrm.platform.application.approval;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import vn.sspack.hrm.platform.application.audit.AuditEntity;
import vn.sspack.hrm.platform.application.audit.AuditLogService;
import vn.sspack.hrm.platform.application.audit.AuditLogService.Action;
import vn.sspack.hrm.platform.domain.approval.ApprovalAction;
import vn.sspack.hrm.platform.domain.approval.ApprovalRequest;
import vn.sspack.hrm.platform.domain.approval.ApprovalRuleException;
import vn.sspack.hrm.platform.domain.approval.ApprovalStatus;
import vn.sspack.hrm.platform.domain.approval.ApprovalWorkflow;
import vn.sspack.hrm.platform.infrastructure.persistence.ApprovalRequestRepository;
import vn.sspack.hrm.platform.infrastructure.persistence.ApprovalWorkflowRepository;
import vn.sspack.hrm.shared.api.RequestActor;
import vn.sspack.hrm.shared.error.ApiException;

/**
 * Bộ máy phê duyệt (PLT-06). Quy tắc chuyển cấp nằm ở {@link ApprovalRequest}; lớp này nạp dữ liệu, khóa dòng,
 * ghi audit và phát sự kiện.
 *
 * <p>Chụp cấu hình: {@link #submit} chép các cấp của luồng vào phiếu. Từ đó {@link #decide} không đọc lại
 * {@code approval_workflows}, nên đổi hay tắt luồng chỉ có tác dụng với đơn gửi sau. Điều được chụp là quy tắc của
 * cấp; người cụ thể được chốt vào {@code approval_request_approvers} khi cấp bắt đầu.
 *
 * <p>Đồng thời: {@link #decide} và {@link #cancel} khóa dòng phiếu rồi mới kiểm tra, nên hai người cùng cấp bấm
 * cùng lúc thì người sau thấy kết quả của người trước và nhận 409 (đơn đã xong hoặc đã sang cấp khác).
 *
 * <p>Ngoài các lỗi nêu ở {@link ApprovalGateway}: {@link #submit} ném 422 {@code APPROVAL_WORKFLOW_INACTIVE} khi
 * loại đơn chưa có luồng đang bật và 409 {@code APPROVAL_ALREADY_SUBMITTED} khi đối tượng đã có phiếu đang chờ hoặc
 * đã duyệt (bị từ chối hoặc rút thì gửi lại được, tạo phiếu mới); phiếu không tồn tại là 404
 * {@code APPROVAL_REQUEST_NOT_FOUND}. Các hàm theo mã đối tượng luôn dùng phiếu mới nhất.
 */
@Service
public class ApprovalEngine implements ApprovalGateway {

    private final ApprovalWorkflowRepository workflows;
    private final ApprovalRequestRepository requests;
    private final ApproverResolver approvers;
    private final EntityManager entityManager;
    private final AuditLogService audit;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    ApprovalEngine(ApprovalWorkflowRepository workflows, ApprovalRequestRepository requests,
                   ApproverResolver approvers, EntityManager entityManager, AuditLogService audit,
                   ApplicationEventPublisher events, Clock clock) {
        this.workflows = workflows;
        this.requests = requests;
        this.approvers = approvers;
        this.entityManager = entityManager;
        this.audit = audit;
        this.events = events;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public long submit(RequestActor requester, ApprovalRequestType type, long referenceId) {
        long companyId = requester.companyId();
        ApprovalWorkflow workflow = workflows.findByCompanyIdAndRequestType(companyId, type)
                .orElseThrow(ApprovalRuleException::workflowInactive);
        find(companyId, type, referenceId)
                .filter(r -> r.isPending() || r.getStatus() == ApprovalStatus.APPROVED)
                .ifPresent(r -> {
                    throw alreadySubmitted();
                });
        ApprovalRequest request = ApprovalRequest.submit(workflow, referenceId, requester.userId(),
                approvers.forRequester(companyId, requester.userId()), now());
        try {
            requests.saveAndFlush(request);
        } catch (DataIntegrityViolationException e) {
            // Hai lần gửi cùng lúc: uq_approval_requests_open chặn lần sau
            throw alreadySubmitted();
        }
        audit.record(companyId, requester.userId(), Action.CREATE, AuditEntity.APPROVAL_REQUESTS, request.getId(),
                null, snapshot(request), requester.ipAddress());
        publishStepStarted(request);
        return request.getId();
    }

    @Override
    @Transactional
    public void decide(RequestActor approver, ApprovalRequestType type, long referenceId, int expectedStep,
                       Decision decision, String comment) {
        ApprovalRequest request = lock(approver.companyId(), type, referenceId);
        Map<String, Object> before = snapshot(request);
        int decidedStep = request.getCurrentStep();
        request.decide(approver.userId(), expectedStep, decision, comment,
                approvers.forRequester(request.getCompanyId(), request.getRequesterId()), now());
        requests.flush();

        String note = request.actionOf(decidedStep).map(ApprovalAction::comment).orElse(null);
        Map<String, Object> after = snapshot(request);
        after.put("decidedStep", decidedStep);
        after.put("decision", decision.name());
        after.put("comment", note);
        audit.record(approver.companyId(), approver.userId(), Action.UPDATE, AuditEntity.APPROVAL_REQUESTS,
                request.getId(), before, after, approver.ipAddress());

        if (request.isPending()) {
            publishStepStarted(request);
        } else {
            events.publishEvent(new ApprovalCompleted(request.getCompanyId(), type, referenceId,
                    request.getRequesterId(), request.getStatus() == ApprovalStatus.APPROVED, approver.userId(),
                    note));
        }
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void cancel(RequestActor requester, ApprovalRequestType type, long referenceId) {
        ApprovalRequest request = lock(requester.companyId(), type, referenceId);
        Map<String, Object> before = snapshot(request);
        request.cancel(requester.userId(), now());
        requests.flush();
        audit.record(requester.companyId(), requester.userId(), Action.UPDATE, AuditEntity.APPROVAL_REQUESTS,
                request.getId(), before, snapshot(request), requester.ipAddress());
    }

    @Override
    @Transactional(readOnly = true)
    public List<PendingApproval> pendingFor(long companyId, long approverUserId, ApprovalRequestType type) {
        return requests.findPendingFor(companyId, approverUserId, type).stream()
                .map(r -> new PendingApproval(r.getId(), type, r.getReferenceId(), r.getRequesterId(),
                        r.getCurrentStep(), r.totalSteps(), r.getCreatedAt()))
                .toList();
    }

    /**
     * {@inheritDoc}
     *
     * <p>Cấp bị bỏ qua vì không có người duyệt không nằm trong kết quả. Khi đơn còn chờ, các cấp phía sau có danh
     * sách người duyệt rỗng vì chưa chốt.
     */
    @Override
    @Transactional(readOnly = true)
    public Optional<List<StepProgress>> progress(long companyId, ApprovalRequestType type, long referenceId) {
        return find(companyId, type, referenceId)
                .map(r -> r.relevantSteps().stream().map(step -> toProgress(r, step)).toList());
    }

    // ================================================================= nội bộ

    private static StepProgress toProgress(ApprovalRequest request, int step) {
        List<Long> approverIds = List.copyOf(request.approversOf(step));
        return request.actionOf(step)
                .map(a -> new StepProgress(step, approverIds, a.decision(), a.approverId(), a.comment(), a.actedAt()))
                .orElseGet(() -> new StepProgress(step, approverIds, null, null, null, null));
    }

    private Optional<ApprovalRequest> find(long companyId, ApprovalRequestType type, long referenceId) {
        return requests.findFirstByCompanyIdAndRequestTypeAndReferenceIdOrderByIdDesc(companyId, type, referenceId);
    }

    /**
     * Khóa dòng phiếu rồi đọc lại từ CSDL: phiếu có thể đã nằm trong persistence context của nơi gọi với trạng thái
     * cũ, nên chỉ truy vấn kèm khóa là chưa đủ.
     */
    private ApprovalRequest lock(long companyId, ApprovalRequestType type, long referenceId) {
        ApprovalRequest request = find(companyId, type, referenceId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "APPROVAL_REQUEST_NOT_FOUND",
                        "Không tìm thấy đơn trong luồng phê duyệt."));
        entityManager.refresh(request, LockModeType.PESSIMISTIC_WRITE);
        return request;
    }

    private void publishStepStarted(ApprovalRequest request) {
        events.publishEvent(new ApprovalStepStarted(request.getCompanyId(), request.getRequestType(),
                request.getReferenceId(), request.getRequesterId(), request.getCurrentStep(),
                request.approversOf(request.getCurrentStep())));
    }

    private static Map<String, Object> snapshot(ApprovalRequest request) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("requestType", request.getRequestType().name());
        value.put("referenceId", request.getReferenceId());
        value.put("status", request.getStatus().name());
        value.put("currentStep", request.getCurrentStep());
        value.put("approverUserIds", List.copyOf(request.approversOf(request.getCurrentStep())));
        return value;
    }

    private static ApiException alreadySubmitted() {
        return new ApiException(HttpStatus.CONFLICT, "APPROVAL_ALREADY_SUBMITTED",
                "Đơn đã được gửi duyệt trước đó.");
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}
