package vn.sspack.hrm.leave.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.sspack.hrm.employee.application.EmployeeRefService;
import vn.sspack.hrm.employee.application.EmployeeRefService.EmployeeRef;
import vn.sspack.hrm.employee.application.EmployeeScopeService;
import vn.sspack.hrm.employee.application.EmployeeScopeService.EmployeeScope;
import vn.sspack.hrm.leave.application.LeaveRequestViews.LeaveRequestView;
import vn.sspack.hrm.leave.application.LeaveRequestViews.StepView;
import vn.sspack.hrm.leave.domain.LeaveDay;
import vn.sspack.hrm.leave.domain.LeaveDayCalculator;
import vn.sspack.hrm.leave.domain.LeaveRequest;
import vn.sspack.hrm.leave.domain.LeaveRequest.Period;
import vn.sspack.hrm.leave.domain.LeaveRequestStatus;
import vn.sspack.hrm.leave.domain.LeaveType;
import vn.sspack.hrm.leave.infrastructure.persistence.LeaveRequestRepository;
import vn.sspack.hrm.leave.infrastructure.persistence.LeaveTypeRepository;
import vn.sspack.hrm.platform.application.approval.ApprovalGateway;
import vn.sspack.hrm.platform.application.approval.ApprovalGateway.StepProgress;
import vn.sspack.hrm.platform.application.approval.ApprovalRequestType;
import vn.sspack.hrm.platform.application.audit.AuditEntity;
import vn.sspack.hrm.platform.application.audit.AuditLogService;
import vn.sspack.hrm.platform.application.audit.AuditLogService.Action;
import vn.sspack.hrm.shared.api.RequestActor;
import vn.sspack.hrm.shared.error.ApiException;

/**
 * LEV-02: nhân viên xem trước, gửi, theo dõi và rút đơn nghỉ. Kết quả duyệt do {@link LeaveApprovalListener} ghi.
 *
 * <p>Thứ tự khóa, giống nhau ở rút đơn và duyệt: phiếu duyệt, rồi đơn nghỉ, rồi quỹ phép theo năm. Nhờ vậy rút và
 * duyệt cùng lúc không khóa chéo; người tới sau thấy phiếu đã xong và nhận 409, quỹ chỉ đổi một lần.
 *
 * <p>Gửi đơn chỉ gọi {@code hold}, không gọi {@code shortage} trước: hàm đó nạp quỹ không khóa vào persistence
 * context và làm lần đọc có khóa sau đó thấy số cũ.
 */
@Service
public class LeaveRequestService {

    public record SubmitCommand(Long leaveTypeId, Period period, String reason) {
    }

    public enum ExclusionReason { WEEKEND, HOLIDAY }

    public record ExcludedDay(LocalDate date, ExclusionReason reason) {
    }

    /**
     * @param totalDays     0 khi cả khoảng rơi vào ngày nghỉ: không gửi được
     * @param shortageDays  số ngày phép còn thiếu; luôn 0 với loại không trừ quỹ
     */
    public record PreviewView(BigDecimal totalDays, List<ExcludedDay> excludedDays, boolean deductBalance,
                              BigDecimal shortageDays) {
    }

    public record LeaveRequestDetail(LeaveRequestView request, List<StepView> steps) {
    }

    private record Plan(EmployeeRef employee, LeaveType type, List<LeaveDay> days, BigDecimal total,
                        Set<LocalDate> holidays) {
    }

    private final LeaveRequestRepository requests;
    private final LeaveTypeRepository types;
    private final HolidayService holidays;
    private final LeaveBalanceService balances;
    private final LeaveRequestViews views;
    private final EmployeeRefService employees;
    private final EmployeeScopeService scopes;
    private final ApprovalGateway approvals;
    private final EntityManager entityManager;
    private final AuditLogService audit;
    private final Clock clock;

    public LeaveRequestService(LeaveRequestRepository requests, LeaveTypeRepository types, HolidayService holidays,
                               LeaveBalanceService balances, LeaveRequestViews views, EmployeeRefService employees,
                               EmployeeScopeService scopes, ApprovalGateway approvals, EntityManager entityManager,
                               AuditLogService audit, Clock clock) {
        this.requests = requests;
        this.types = types;
        this.holidays = holidays;
        this.balances = balances;
        this.views = views;
        this.employees = employees;
        this.scopes = scopes;
        this.approvals = approvals;
        this.entityManager = entityManager;
        this.audit = audit;
        this.clock = clock;
    }

    // ================================================================= đọc

    /**
     * Tính thử một đơn, không ghi gì. Lỗi khoảng ngày, loại nghỉ, trùng đơn ném như lúc gửi; thiếu phép và không có
     * ngày làm việc nào thì trả trong kết quả để giao diện giải thích.
     */
    @Transactional(readOnly = true)
    public PreviewView preview(long companyId, long userId, Long leaveTypeId, Period period) {
        Plan plan = plan(companyId, userId, leaveTypeId, period);
        ensureNoOverlap(plan.employee().id(), period);
        BigDecimal shortage = plan.type().isDeductBalance()
                ? balances.shortage(companyId, plan.employee().id(), plan.days())
                : BigDecimal.ZERO.setScale(1);
        return new PreviewView(plan.total(), excluded(period, plan.holidays()), plan.type().isDeductBalance(),
                shortage);
    }

    /** Đơn của chính người đang đăng nhập, ngày nghỉ mới nhất trước. */
    @Transactional(readOnly = true)
    public Page<LeaveRequestView> mine(long companyId, long userId, Pageable pageable) {
        EmployeeRef me = me(companyId, userId);
        return page(companyId, requests.search(companyId, null, false, List.of(me.id()), unsorted(pageable)));
    }

    /**
     * Đơn trong phạm vi dữ liệu của người xem, không kèm lý do nghỉ của người khác. Phạm vi hẹp hơn ALL chỉ gồm
     * nhân viên đang làm việc.
     */
    @Transactional(readOnly = true)
    public Page<LeaveRequestView> list(long companyId, long userId, LeaveRequestStatus status, Pageable pageable) {
        EmployeeScope scope = scopes.scopeOf(companyId, userId);
        Set<Long> visible = scope.all() ? Set.of(-1L) : visibleEmployees(companyId, scope);
        if (visible.isEmpty()) {
            return Page.empty(pageable);
        }
        return page(companyId, requests.search(companyId, status, scope.all(), visible, unsorted(pageable)))
                .map(v -> v.employeeId().equals(scope.selfEmployeeId()) ? v : v.withoutReason());
    }

    /**
     * Chi tiết và tiến trình duyệt. Chủ đơn, người duyệt của đơn, hoặc người có {@code leave:read} trong phạm vi
     * xem được; người khác nhận 404 để không lộ đơn có tồn tại.
     */
    @Transactional(readOnly = true)
    public LeaveRequestDetail detail(long companyId, long userId, boolean canRead, long id) {
        LeaveRequest request = load(companyId, id);
        List<StepProgress> progress = approvals.progress(companyId, ApprovalRequestType.LEAVE, id)
                .orElse(List.of());
        EmployeeRef owner = employees.refs(companyId, List.of(request.getEmployeeId())).get(request.getEmployeeId());
        boolean allowed = Long.valueOf(userId).equals(owner.userId())
                || progress.stream().anyMatch(p -> p.approverUserIds().contains(userId))
                || canRead && scopes.scopeOf(companyId, userId).covers(owner.id(), owner.departmentId());
        if (!allowed) {
            throw notFound();
        }
        return new LeaveRequestDetail(views.of(companyId, List.of(request)).get(0),
                views.steps(companyId, progress));
    }

    // ================================================================= ghi

    /** Gửi đơn: lưu, giữ phép, đưa vào luồng duyệt trong một transaction. */
    @Transactional
    public LeaveRequestView submit(RequestActor actor, SubmitCommand command) {
        Period period = command.period();
        Plan plan = plan(actor.companyId(), actor.userId(), command.leaveTypeId(), period);
        long employeeId = plan.employee().id();
        requests.lockEmployee(employeeId);
        ensureNoOverlap(employeeId, period);
        LeaveRequest request = LeaveRequest.submit(actor.companyId(), employeeId, plan.type(), period, plan.total(),
                command.reason(), now());
        try {
            requests.saveAndFlush(request);
        } catch (DataIntegrityViolationException e) {
            // Chốt chặn cuối là ex_leave_no_overlap, cùng quy tắc theo ngày với ensureNoOverlap
            throw overlap();
        }
        audit.record(actor.companyId(), actor.userId(), Action.CREATE, AuditEntity.LEAVE_REQUESTS, request.getId(),
                null, snapshot(request), actor.ipAddress());
        if (plan.type().isDeductBalance()) {
            balances.hold(actor, employeeId, request.getId(), plan.days());
        }
        approvals.submit(actor, ApprovalRequestType.LEAVE, request.getId());
        return views.of(actor.companyId(), List.of(request)).get(0);
    }

    /** Người gửi rút đơn đang chờ duyệt; phép đang giữ được trả ngay. */
    @Transactional
    public LeaveRequestView cancel(RequestActor actor, long id) {
        LeaveRequest request = load(actor.companyId(), id);
        boolean mine = employees.byUser(actor.companyId(), actor.userId())
                .filter(e -> e.id().equals(request.getEmployeeId())).isPresent();
        if (!mine) {
            throw notFound();
        }
        request.ensurePending();
        approvals.cancel(actor, ApprovalRequestType.LEAVE, id);
        entityManager.refresh(request, LockModeType.PESSIMISTIC_WRITE);
        Map<String, Object> before = snapshot(request);
        request.cancel(now());
        requests.flush();
        audit.record(actor.companyId(), actor.userId(), Action.UPDATE, AuditEntity.LEAVE_REQUESTS, id, before,
                snapshot(request), actor.ipAddress());
        if (types.getReferenceById(request.getLeaveTypeId()).isDeductBalance()) {
            balances.release(actor, id);
        }
        return views.of(actor.companyId(), List.of(request)).get(0);
    }

    // ================================================================= nội bộ

    private Plan plan(long companyId, long userId, Long leaveTypeId, Period period) {
        EmployeeRef me = me(companyId, userId);
        if (!me.working()) {
            throw new ApiException(HttpStatus.CONFLICT, "LEAVE_EMPLOYEE_NOT_WORKING",
                    "Hồ sơ của bạn đã nghỉ việc nên không gửi được đơn nghỉ.");
        }
        LeaveType type = types.findByIdAndCompanyId(leaveTypeId, companyId).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND, "LEAVE_TYPE_NOT_FOUND", "Không tìm thấy loại nghỉ."));
        LeaveRequest.checkPeriod(period, me.hireDate(), LocalDate.now(clock));
        LeaveChecks.year(period.endDate().getYear());
        Set<LocalDate> holidayDates = holidays.datesBetween(companyId, period.startDate(), period.endDate());
        List<LeaveDay> days = LeaveDayCalculator.workingDays(period.startDate(), period.startHalf(),
                period.endDate(), period.endHalf(), holidayDates);
        BigDecimal total = LeaveDayCalculator.sum(days);
        LeaveRequest.checkType(type, total);
        return new Plan(me, type, days, total, holidayDates);
    }

    /** Hồ sơ của người đăng nhập, kể cả đã nghỉ việc (vẫn xem được đơn cũ). */
    private EmployeeRef me(long companyId, long userId) {
        return employees.byUser(companyId, userId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                "LEAVE_EMPLOYEE_NOT_LINKED",
                "Tài khoản của bạn chưa gắn với hồ sơ nhân viên nên chưa dùng được đơn nghỉ."));
    }

    private void ensureNoOverlap(long employeeId, Period period) {
        if (requests.overlaps(employeeId, period.startDate(), period.endDate(), LeaveRequestStatus.OCCUPYING)) {
            throw overlap();
        }
    }

    private static List<ExcludedDay> excluded(Period period, Set<LocalDate> holidayDates) {
        return period.startDate().datesUntil(period.endDate().plusDays(1))
                .map(date -> exclusion(date, holidayDates).map(reason -> new ExcludedDay(date, reason)))
                .flatMap(Optional::stream).toList();
    }

    private static Optional<ExclusionReason> exclusion(LocalDate date, Collection<LocalDate> holidayDates) {
        if (holidayDates.contains(date)) {
            return Optional.of(ExclusionReason.HOLIDAY);
        }
        return date.getDayOfWeek().compareTo(DayOfWeek.SATURDAY) >= 0 ? Optional.of(ExclusionReason.WEEKEND)
                : Optional.empty();
    }

    private Set<Long> visibleEmployees(long companyId, EmployeeScope scope) {
        Set<Long> ids = employees.working(companyId).stream()
                .filter(e -> scope.covers(e.id(), e.departmentId()))
                .map(EmployeeRef::id).collect(Collectors.toCollection(HashSet::new));
        if (scope.selfEmployeeId() != null) {
            ids.add(scope.selfEmployeeId());
        }
        return ids;
    }

    private Page<LeaveRequestView> page(long companyId, Page<LeaveRequest> found) {
        return new PageImpl<>(views.of(companyId, found.getContent()), found.getPageable(),
                found.getTotalElements());
    }

    private static Pageable unsorted(Pageable pageable) {
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
    }

    private LeaveRequest load(long companyId, long id) {
        return requests.findByIdAndCompanyId(id, companyId).orElseThrow(LeaveRequestService::notFound);
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "LEAVE_REQUEST_NOT_FOUND", "Không tìm thấy đơn nghỉ.");
    }

    private static ApiException overlap() {
        return new ApiException(HttpStatus.CONFLICT, "LEAVE_REQUEST_OVERLAP",
                "Bạn đã có đơn nghỉ chờ duyệt hoặc đã duyệt trong khoảng ngày này.");
    }

    /** Không ghi lý do nghỉ: người xem nhật ký không nhất thiết có quyền xem đơn. */
    static Map<String, Object> snapshot(LeaveRequest r) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("employeeId", r.getEmployeeId());
        value.put("leaveTypeId", r.getLeaveTypeId());
        value.put("startDate", r.getStartDate().toString());
        value.put("startHalf", r.getStartHalf().name());
        value.put("endDate", r.getEndDate().toString());
        value.put("endHalf", r.getEndHalf().name());
        value.put("totalDays", r.getTotalDays());
        value.put("status", r.getStatus().name());
        return value;
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}
