package vn.sspack.hrm.leave.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import vn.sspack.hrm.leave.application.LeaveRequestViews.LeaveRequestView;
import vn.sspack.hrm.leave.domain.DayPart;
import vn.sspack.hrm.leave.domain.LeaveRequest;
import vn.sspack.hrm.leave.infrastructure.persistence.LeaveRequestRepository;
import vn.sspack.hrm.platform.application.approval.ApprovalCompleted;
import vn.sspack.hrm.platform.application.approval.ApprovalRequestType;
import vn.sspack.hrm.platform.application.approval.ApprovalStepStarted;
import vn.sspack.hrm.platform.application.audit.AuditEntity;
import vn.sspack.hrm.platform.application.audit.AuditLogService;
import vn.sspack.hrm.platform.application.audit.AuditLogService.Action;
import vn.sspack.hrm.platform.application.notification.NotificationSender;
import vn.sspack.hrm.platform.application.notification.NotificationSender.Message;
import vn.sspack.hrm.platform.application.notification.NotificationType;
import vn.sspack.hrm.shared.api.RequestActor;
import vn.sspack.hrm.shared.audit.NoAudit;

/**
 * Nối bộ máy phê duyệt với đơn nghỉ. Chạy đồng bộ trong transaction của lượt gửi hoặc lượt duyệt, nên trạng thái
 * đơn, quỹ phép và thông báo cùng thành công hoặc cùng bị hủy với quyết định.
 *
 * <p>Thông báo cũng đi qua email nên không bao giờ chứa lý do nghỉ hay lý do từ chối (có thể là chuyện sức khỏe);
 * người nhận đăng nhập để xem.
 */
@Component
public class LeaveApprovalListener {

    static final String APPROVER_LINK = "/approvals";
    static final String REQUESTER_LINK = "/leave/requests";

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final LeaveRequestRepository requests;
    private final LeaveRequestViews views;
    private final LeaveBalanceService balances;
    private final NotificationSender notifications;
    private final EntityManager entityManager;
    private final AuditLogService audit;
    private final Clock clock;

    LeaveApprovalListener(LeaveRequestRepository requests, LeaveRequestViews views, LeaveBalanceService balances,
                          NotificationSender notifications, EntityManager entityManager, AuditLogService audit,
                          Clock clock) {
        this.requests = requests;
        this.views = views;
        this.balances = balances;
        this.notifications = notifications;
        this.entityManager = entityManager;
        this.audit = audit;
        this.clock = clock;
    }

    /** Một cấp bắt đầu chờ: báo cho từng người duyệt của cấp đó. */
    @EventListener(condition = "#event.type().name() == 'LEAVE'")
    @Transactional(propagation = Propagation.MANDATORY)
    @NoAudit("Chỉ gửi thông báo; việc gửi đơn và chuyển cấp đã được ghi audit ở đơn nghỉ và phiếu duyệt")
    public void onStepStarted(ApprovalStepStarted event) {
        LeaveRequestView view = view(event.companyId(), load(event.companyId(), event.referenceId()));
        String title = "Đơn nghỉ chờ duyệt: " + view.employeeName();
        String body = view.employeeName() + " xin nghỉ " + describe(view) + ".";
        event.approverUserIds().forEach(userId -> notifications.send(new Message(event.companyId(), userId,
                NotificationType.LEAVE_PENDING, title, body, APPROVER_LINK)));
    }

    /** Có kết quả cuối: đổi trạng thái, trừ hẳn hoặc trả phép đang giữ, báo người gửi. */
    @EventListener(condition = "#event.type().name() == 'LEAVE'")
    @Transactional(propagation = Propagation.MANDATORY)
    public void onCompleted(ApprovalCompleted event) {
        LeaveRequest request = load(event.companyId(), event.referenceId());
        entityManager.refresh(request, LockModeType.PESSIMISTIC_WRITE);
        Map<String, Object> before = LeaveRequestService.snapshot(request);
        request.complete(event.approved(), OffsetDateTime.now(clock));
        requests.flush();
        audit.record(event.companyId(), event.decidedByUserId(), Action.UPDATE, AuditEntity.LEAVE_REQUESTS,
                request.getId(), before, LeaveRequestService.snapshot(request), null);

        LeaveRequestView view = view(event.companyId(), request);
        if (view.deductBalance()) {
            // Sự kiện không mang IP; IP của người duyệt nằm ở dòng audit của phiếu duyệt
            RequestActor approver = new RequestActor(event.companyId(), event.decidedByUserId(), null);
            if (event.approved()) {
                balances.deduct(approver, request.getId());
            } else {
                balances.release(approver, request.getId());
            }
        }
        notifications.send(new Message(event.companyId(), event.requesterUserId(),
                event.approved() ? NotificationType.LEAVE_APPROVED : NotificationType.LEAVE_REJECTED,
                event.approved() ? "Đơn nghỉ đã được duyệt" : "Đơn nghỉ bị từ chối",
                "Đơn nghỉ " + describe(view) + (event.approved() ? " đã được duyệt." : " bị từ chối."),
                REQUESTER_LINK));
    }

    private LeaveRequest load(long companyId, long id) {
        return requests.findByIdAndCompanyId(id, companyId).orElseThrow(() -> new IllegalStateException(
                "Phiếu duyệt trỏ tới đơn nghỉ không tồn tại: " + id));
    }

    private LeaveRequestView view(long companyId, LeaveRequest request) {
        return views.of(companyId, List.of(request)).get(0);
    }

    /** Vd "Phép năm từ chiều 05/03/2026 đến 06/03/2026 (1,5 ngày)". */
    static String describe(LeaveRequestView v) {
        String range = v.startDate().equals(v.endDate())
                ? " " + part(v.startHalf()) + "ngày " + DATE.format(v.startDate())
                : " từ " + point(v.startHalf(), v.startDate()) + " đến " + point(v.endHalf(), v.endDate());
        return v.leaveTypeName() + range + " (" + days(v.totalDays()) + " ngày)";
    }

    private static String point(DayPart part, LocalDate date) {
        return part(part) + DATE.format(date);
    }

    private static String part(DayPart part) {
        return switch (part) {
            case FULL -> "";
            case MORNING -> "sáng ";
            case AFTERNOON -> "chiều ";
        };
    }

    private static String days(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString().replace('.', ',');
    }
}
