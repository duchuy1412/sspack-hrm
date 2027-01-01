package vn.sspack.hrm.leave.application;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.sspack.hrm.leave.application.LeaveRequestService.LeaveRequestDetail;
import vn.sspack.hrm.leave.application.LeaveRequestViews.LeaveRequestView;
import vn.sspack.hrm.leave.infrastructure.persistence.LeaveRequestRepository;
import vn.sspack.hrm.platform.application.approval.ApprovalGateway;
import vn.sspack.hrm.platform.application.approval.ApprovalGateway.Decision;
import vn.sspack.hrm.platform.application.approval.ApprovalGateway.PendingApproval;
import vn.sspack.hrm.platform.application.approval.ApprovalRequestType;
import vn.sspack.hrm.shared.api.RequestActor;
import vn.sspack.hrm.shared.error.ApiException;

/**
 * LEV-03: duyệt và từ chối đơn nghỉ. Bộ máy phê duyệt kiểm người duyệt và cấp, {@link LeaveApprovalListener} đổi
 * trạng thái đơn và quỹ phép trong cùng transaction.
 *
 * <p>{@link #decide} và {@link #approveBatch} cố ý không mở transaction: mỗi quyết định là transaction riêng của bộ
 * máy phê duyệt, nên trong một lượt duyệt loạt, đơn lỗi không kéo đơn khác hủy theo.
 */
@Service
public class LeaveApprovalService {

    private static final Logger log = LoggerFactory.getLogger(LeaveApprovalService.class);

    /** Đơn chờ duyệt kèm cấp hiện tại; người duyệt gửi lại cấp này khi quyết định. */
    public record PendingLeaveView(LeaveRequestView request, int currentStep, int totalSteps) {
    }

    public record ApproveCommand(Long id, int step) {
    }

    /** @param errorCode null khi duyệt được */
    public record BatchItemResult(Long id, boolean approved, String errorCode, String errorMessage) {
    }

    private final LeaveRequestRepository requests;
    private final LeaveRequestService requestService;
    private final LeaveRequestViews views;
    private final ApprovalGateway approvals;

    public LeaveApprovalService(LeaveRequestRepository requests, LeaveRequestService requestService,
                                LeaveRequestViews views, ApprovalGateway approvals) {
        this.requests = requests;
        this.requestService = requestService;
        this.views = views;
        this.approvals = approvals;
    }

    /** Đơn đang chờ đúng người này duyệt ở cấp hiện tại, cũ nhất trước. */
    @Transactional(readOnly = true)
    public List<PendingLeaveView> pending(long companyId, long userId) {
        List<PendingApproval> waiting = approvals.pendingFor(companyId, userId, ApprovalRequestType.LEAVE);
        if (waiting.isEmpty()) {
            return List.of();
        }
        Map<Long, LeaveRequestView> byId = views.of(companyId, requests.findByCompanyIdAndIdIn(companyId,
                        waiting.stream().map(PendingApproval::referenceId).toList())).stream()
                .collect(Collectors.toMap(LeaveRequestView::id, Function.identity()));
        return waiting.stream().filter(p -> byId.containsKey(p.referenceId()))
                .map(p -> new PendingLeaveView(byId.get(p.referenceId()), p.currentStep(), p.totalSteps()))
                .toList();
    }

    /** @param step cấp người duyệt đang thấy; đơn đã sang cấp khác thì 409 {@code APPROVAL_STEP_CHANGED} */
    public LeaveRequestDetail decide(RequestActor actor, long id, int step, Decision decision, String comment) {
        approvals.decide(actor, ApprovalRequestType.LEAVE, id, step, decision, comment);
        return requestService.detail(actor.companyId(), actor.userId(), false, id);
    }

    /** Duyệt từng đơn độc lập, trả kết quả theo thứ tự gửi lên. */
    public List<BatchItemResult> approveBatch(RequestActor actor, List<ApproveCommand> items) {
        return items.stream().map(item -> approveOne(actor, item)).toList();
    }

    private BatchItemResult approveOne(RequestActor actor, ApproveCommand item) {
        try {
            approvals.decide(actor, ApprovalRequestType.LEAVE, item.id(), item.step(), Decision.APPROVE, null);
            return new BatchItemResult(item.id(), true, null, null);
        } catch (ApiException e) {
            return new BatchItemResult(item.id(), false, e.code(), e.getMessage());
        } catch (ObjectOptimisticLockingFailureException e) {
            return new BatchItemResult(item.id(), false, "CONCURRENT_MODIFICATION",
                    "Dữ liệu vừa được người khác thay đổi. Vui lòng tải lại và thử lại.");
        } catch (RuntimeException e) {
            // Các đơn trước đã duyệt xong: phải trả được kết quả của chúng thay vì một lỗi 500 chung
            log.error("Không duyệt được đơn nghỉ {} trong lượt duyệt loạt", item.id(), e);
            return new BatchItemResult(item.id(), false, "INTERNAL_ERROR",
                    "Đã xảy ra lỗi hệ thống. Vui lòng thử lại sau.");
        }
    }
}
