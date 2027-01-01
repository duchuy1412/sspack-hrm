package vn.sspack.hrm.leave.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.sspack.hrm.employee.application.EmployeeRefService;
import vn.sspack.hrm.employee.application.EmployeeRefService.EmployeeRef;
import vn.sspack.hrm.employee.application.EmployeeScopeService;
import vn.sspack.hrm.employee.application.EmployeeScopeService.EmployeeScope;
import vn.sspack.hrm.leave.domain.LeaveBalance;
import vn.sspack.hrm.leave.domain.LeaveBalance.Allocation;
import vn.sspack.hrm.leave.domain.LeaveBalanceTransaction;
import vn.sspack.hrm.leave.domain.LeaveBalanceTransaction.Type;
import vn.sspack.hrm.leave.domain.LeaveDay;
import vn.sspack.hrm.leave.domain.LeavePolicy;
import vn.sspack.hrm.leave.domain.LeaveType;
import vn.sspack.hrm.leave.infrastructure.persistence.LeaveBalanceRepository;
import vn.sspack.hrm.leave.infrastructure.persistence.LeaveBalanceTransactionRepository;
import vn.sspack.hrm.leave.infrastructure.persistence.LeavePolicyRepository;
import vn.sspack.hrm.leave.infrastructure.persistence.LeaveTypeRepository;
import vn.sspack.hrm.org.application.OrgDirectory;
import vn.sspack.hrm.org.application.OrgDirectory.DepartmentRef;
import vn.sspack.hrm.platform.application.audit.AuditEntity;
import vn.sspack.hrm.platform.application.audit.AuditLogService;
import vn.sspack.hrm.platform.application.audit.AuditLogService.Action;
import vn.sspack.hrm.shared.api.RequestActor;
import vn.sspack.hrm.shared.error.ApiException;

/**
 * Quỹ phép năm. Mỗi nhân viên có một quỹ mỗi năm, đứng tên loại ANNUAL; mọi loại nghỉ có cờ trừ quỹ phép đều
 * dùng chung quỹ này, nên nơi gọi chỉ giữ/trừ khi loại nghỉ có cờ đó.
 *
 * <p>{@link #hold}, {@link #release}, {@link #deduct} gắn với mã đơn nghỉ: số ngày cần trả hoặc trừ được lấy từ
 * lịch sử giữ của chính đơn đó, nơi gọi không truyền lại. Đơn vắt qua hai năm trừ vào quỹ của từng năm. Các hàm
 * này không tự kiểm tra quyền trên nhân viên; nơi gọi phải kiểm tra trước.
 */
@Service
public class LeaveBalanceService {

    /**
     * @param opened               quỹ đã được tạo; false là số tạm tính theo chính sách, chưa lưu
     * @param carriedRemainingDays phép năm cũ chưa dùng; không còn dùng được sau {@code carryExpireOn}
     * @param carriedOutDays       đã chuyển sang năm sau khi chốt quỹ
     * @param availableDays        dùng được tại {@code availableAt}
     * @param availableAt          hôm nay, hoặc ngày đầu/cuối năm khi xem năm khác
     */
    public record BalanceView(int year, boolean opened, BigDecimal entitledDays, BigDecimal carriedDays,
                              BigDecimal carriedRemainingDays, LocalDate carryExpireOn, BigDecimal carriedOutDays,
                              BigDecimal usedDays, BigDecimal pendingDays, BigDecimal availableDays,
                              LocalDate availableAt) {
    }

    public record EmployeeBalanceView(Long employeeId, String employeeCode, String fullName, String departmentName,
                                      BalanceView balance) {
    }

    /**
     * @param opened          số quỹ vừa tạo
     * @param carriedEmployees số người được chuyển phép trong lần chạy này
     * @param carriedDays     tổng số ngày chuyển trong lần chạy này
     * @param withoutPrevious số người đã vào làm từ năm trước nhưng năm trước chưa có quỹ nên không có gì để chuyển
     */
    public record CloseResult(int year, int employees, int opened, int carriedEmployees, BigDecimal carriedDays,
                              int withoutPrevious) {
    }

    private final LeaveBalanceRepository balances;
    private final LeaveBalanceTransactionRepository transactions;
    private final LeavePolicyRepository policies;
    private final LeaveTypeRepository types;
    private final EmployeeRefService employees;
    private final EmployeeScopeService scopes;
    private final OrgDirectory org;
    private final AuditLogService audit;
    private final Clock clock;

    public LeaveBalanceService(LeaveBalanceRepository balances, LeaveBalanceTransactionRepository transactions,
                               LeavePolicyRepository policies, LeaveTypeRepository types,
                               EmployeeRefService employees, EmployeeScopeService scopes, OrgDirectory org,
                               AuditLogService audit, Clock clock) {
        this.balances = balances;
        this.transactions = transactions;
        this.policies = policies;
        this.types = types;
        this.employees = employees;
        this.scopes = scopes;
        this.org = org;
        this.audit = audit;
        this.clock = clock;
    }

    // ================================================================= đọc

    /** Quỹ của chính người đang đăng nhập. Chỉ đọc: quỹ chưa tạo thì trả số tạm tính theo chính sách. */
    @Transactional(readOnly = true)
    public BalanceView mine(long companyId, long userId, Integer year) {
        int y = yearOrCurrent(year);
        EmployeeRef employee = employees.byUser(companyId, userId).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND, "LEAVE_EMPLOYEE_NOT_LINKED",
                "Tài khoản của bạn chưa gắn với hồ sơ nhân viên nên chưa có quỹ phép."));
        return views(companyId, List.of(employee), y).get(employee.id());
    }

    /** Quỹ của nhân viên đang làm việc trong phạm vi dữ liệu của người xem, xếp theo mã nhân viên. */
    @Transactional(readOnly = true)
    public Page<EmployeeBalanceView> list(long companyId, long userId, Integer year, Pageable pageable) {
        int y = yearOrCurrent(year);
        EmployeeScope scope = scopes.scopeOf(companyId, userId);
        List<EmployeeRef> visible = employees.working(companyId).stream()
                .filter(e -> scope.covers(e.id(), e.departmentId()))
                .sorted(Comparator.comparing(EmployeeRef::code))
                .toList();
        List<EmployeeRef> page = visible.stream().skip(pageable.getOffset()).limit(pageable.getPageSize()).toList();
        Map<Long, BalanceView> views = views(companyId, page, y);
        Map<Long, DepartmentRef> departments = org.departments(companyId,
                page.stream().map(EmployeeRef::departmentId).filter(Objects::nonNull).collect(Collectors.toSet()));
        List<EmployeeBalanceView> content = page.stream()
                .map(e -> new EmployeeBalanceView(e.id(), e.code(), e.fullName(),
                        departments.containsKey(e.departmentId()) ? departments.get(e.departmentId()).name() : null,
                        views.get(e.id())))
                .toList();
        return new PageImpl<>(content, pageable, visible.size());
    }

    /** Số ngày còn thiếu nếu xin nghỉ {@code days}, cộng qua các năm; 0 nếu đủ. Không giữ phép. */
    @Transactional(readOnly = true)
    public BigDecimal shortage(long companyId, long employeeId, Collection<LeaveDay> days) {
        EmployeeRef employee = employee(companyId, employeeId);
        long typeId = annualTypeId(companyId);
        BigDecimal total = BigDecimal.ZERO.setScale(1);
        for (Map.Entry<Integer, List<LeaveDay>> entry : byYear(days).entrySet()) {
            int year = entry.getKey();
            LeaveBalance balance = balances.findByLeaveTypeIdAndBalanceYearAndEmployeeIdIn(typeId, year,
                            List.of(employeeId)).stream().findFirst()
                    .orElseGet(() -> projected(employee, typeId, policy(companyId, year), year));
            total = total.add(balance.shortageFor(entry.getValue()));
        }
        return total;
    }

    // ================================================================= ghi: theo đơn nghỉ

    /** Quỹ của nhân viên trong năm; tạo theo chính sách nếu chưa có. */
    @Transactional
    public BalanceView getOrCreate(RequestActor actor, long employeeId, int year) {
        LeaveBalance balance = lockOrOpen(actor, employee(actor.companyId(), employeeId),
                annualTypeId(actor.companyId()), policy(actor.companyId(), year), year);
        return view(balance, true);
    }

    /**
     * Giữ phép cho đơn đang chờ duyệt. Đơn phải được lưu trước (khóa ngoại). Không đủ ở bất kỳ năm nào thì ném
     * 409 {@code LEAVE_BALANCE_INSUFFICIENT} và cả transaction bị hủy.
     *
     * @param days kết quả của {@code LeaveDayCalculator.workingDays}
     */
    @Transactional
    public void hold(RequestActor actor, long employeeId, long leaveRequestId, Collection<LeaveDay> days) {
        EmployeeRef employee = employee(actor.companyId(), employeeId);
        long typeId = annualTypeId(actor.companyId());
        byYear(days).forEach((year, daysInYear) -> {
            LeaveBalance balance = lockOrOpen(actor, employee, typeId, policy(actor.companyId(), year), year);
            if (!outstanding(balance, leaveRequestId).isEmpty()) {
                throw new ApiException(HttpStatus.CONFLICT, "LEAVE_BALANCE_ALREADY_HELD",
                        "Đơn nghỉ này đã được giữ phép.");
            }
            Map<String, Object> before = snapshot(balance);
            Allocation allocation = balance.hold(daysInYear);
            recordRequestChange(actor, balance, Type.HOLD, allocation, leaveRequestId, before);
        });
    }

    /** Trả phép đang giữ của đơn bị từ chối hoặc hủy khi chưa duyệt. */
    @Transactional
    public void release(RequestActor actor, long leaveRequestId) {
        settle(actor, leaveRequestId, Type.RELEASE);
    }

    /** Trừ hẳn phép đang giữ khi đơn được duyệt cấp cuối. */
    @Transactional
    public void deduct(RequestActor actor, long leaveRequestId) {
        settle(actor, leaveRequestId, Type.DEDUCT);
    }

    private void settle(RequestActor actor, long leaveRequestId, Type type) {
        boolean settled = false;
        for (LeaveBalance balance : balances.findByRequestForUpdate(leaveRequestId)) {
            Allocation held = outstanding(balance, leaveRequestId);
            if (held.isEmpty()) {
                continue;
            }
            Map<String, Object> before = snapshot(balance);
            if (type == Type.DEDUCT) {
                balance.deduct(held);
            } else {
                balance.release(held);
            }
            recordRequestChange(actor, balance, type, held, leaveRequestId, before);
            settled = true;
        }
        if (!settled) {
            throw new ApiException(HttpStatus.CONFLICT, "LEAVE_BALANCE_NOT_HELD",
                    "Đơn nghỉ này không có phép đang giữ.");
        }
    }

    // ================================================================= ghi: chốt năm

    /**
     * Mở quỹ năm hiện tại cho mọi nhân viên đang làm việc và chuyển phép dư của năm trước. Phần đã chuyển được
     * ghi nhận ở quỹ năm trước ({@code carried_out_days}) nên chạy lại không cộng hai lần; chỉ chuyển thêm phần
     * mới phát sinh. Chỉ nhận năm hiện tại: chuyển trước khi năm cũ kết thúc sẽ làm năm cũ hết phép.
     */
    @Transactional
    public CloseResult closeYear(RequestActor actor, int year) {
        int current = LocalDate.now(clock).getYear();
        if (year != current) {
            throw new ApiException(HttpStatus.CONFLICT, "LEAVE_CLOSE_YEAR_INVALID",
                    "Chỉ chốt được quỹ phép của năm hiện tại (" + current + ").", Map.of("currentYear", current));
        }
        long typeId = annualTypeId(actor.companyId());
        LeavePolicy policy = policy(actor.companyId(), year);
        // Thứ tự khóa cố định (theo mã nhân viên, năm cũ trước năm mới) để hai lượt chốt không khóa chéo nhau
        List<EmployeeRef> working = employees.working(actor.companyId()).stream()
                .sorted(Comparator.comparing(EmployeeRef::id)).toList();
        Set<Long> ids = working.stream().map(EmployeeRef::id).collect(Collectors.toSet());
        int alreadyOpen = ids.isEmpty() ? 0
                : balances.findByLeaveTypeIdAndBalanceYearAndEmployeeIdIn(typeId, year, ids).size();
        int carriedEmployees = 0;
        int withoutPrevious = 0;
        BigDecimal carriedDays = BigDecimal.ZERO.setScale(1);
        for (EmployeeRef employee : working) {
            LeaveBalance previous = balances.findForUpdate(employee.id(), typeId, year - 1).orElse(null);
            LeaveBalance balance = lockOrOpen(actor, employee, typeId, policy, year);
            if (previous == null) {
                withoutPrevious += employee.hireDate().getYear() < year ? 1 : 0;
                continue;
            }
            BigDecimal moved = carry(actor, previous, balance, policy.carryExpireOn(year));
            if (moved.signum() > 0) {
                carriedEmployees++;
                carriedDays = carriedDays.add(moved);
            }
        }
        return new CloseResult(year, working.size(), working.size() - alreadyOpen, carriedEmployees, carriedDays,
                withoutPrevious);
    }

    private BigDecimal carry(RequestActor actor, LeaveBalance from, LeaveBalance to, LocalDate expireOn) {
        if (from.entitledRemaining().signum() <= 0) {
            return BigDecimal.ZERO;
        }
        Map<String, Object> fromBefore = snapshot(from);
        Map<String, Object> toBefore = snapshot(to);
        BigDecimal moved = from.carryOut();
        to.receiveCarry(moved, expireOn);
        transactions.save(LeaveBalanceTransaction.of(from.getId(), Type.CARRY_OVER, moved.negate(),
                "Chuyển sang năm " + to.getBalanceYear(), now()));
        transactions.save(LeaveBalanceTransaction.of(to.getId(), Type.CARRY_OVER, moved,
                "Nhận từ năm " + from.getBalanceYear(), now()));
        balances.flush();
        auditUpdate(actor, from, fromBefore, null);
        auditUpdate(actor, to, toBefore, null);
        return moved;
    }

    // ================================================================= nội bộ

    private LeaveBalance lockOrOpen(RequestActor actor, EmployeeRef employee, long typeId, LeavePolicy policy,
                                    int year) {
        BigDecimal entitled = policy.entitledDays(employee.hireDate(), year);
        boolean created = balances.insertIfAbsent(employee.id(), typeId, year, entitled) == 1;
        LeaveBalance balance = balances.findForUpdate(employee.id(), typeId, year).orElseThrow();
        if (created) {
            transactions.save(LeaveBalanceTransaction.of(balance.getId(), Type.ACCRUE, entitled,
                    "Cấp phép năm " + year, now()));
            audit.record(actor.companyId(), actor.userId(), Action.CREATE, AuditEntity.LEAVE_BALANCES,
                    balance.getId(), null, snapshot(balance), actor.ipAddress());
        }
        return balance;
    }

    private Allocation outstanding(LeaveBalance balance, long leaveRequestId) {
        return LeaveBalanceTransaction.outstandingHold(
                transactions.findByBalanceIdAndLeaveRequestId(balance.getId(), leaveRequestId));
    }

    private void recordRequestChange(RequestActor actor, LeaveBalance balance, Type type, Allocation allocation,
                                     long leaveRequestId, Map<String, Object> before) {
        transactions.save(LeaveBalanceTransaction.ofRequest(balance.getId(), type, allocation, leaveRequestId, now()));
        balances.flush();
        auditUpdate(actor, balance, before, leaveRequestId);
    }

    private void auditUpdate(RequestActor actor, LeaveBalance balance, Map<String, Object> before,
                             Long leaveRequestId) {
        Map<String, Object> after = snapshot(balance);
        if (leaveRequestId != null) {
            after.put("leaveRequestId", leaveRequestId);
        }
        audit.record(actor.companyId(), actor.userId(), Action.UPDATE, AuditEntity.LEAVE_BALANCES, balance.getId(),
                before, after, actor.ipAddress());
    }

    private Map<Long, BalanceView> views(long companyId, List<EmployeeRef> refs, int year) {
        if (refs.isEmpty()) {
            return Map.of();
        }
        long typeId = annualTypeId(companyId);
        LeavePolicy policy = policy(companyId, year);
        Map<Long, LeaveBalance> stored = balances.findByLeaveTypeIdAndBalanceYearAndEmployeeIdIn(typeId, year,
                        refs.stream().map(EmployeeRef::id).toList()).stream()
                .collect(Collectors.toMap(LeaveBalance::getEmployeeId, Function.identity()));
        return refs.stream().collect(Collectors.toMap(EmployeeRef::id, e -> {
            LeaveBalance balance = stored.get(e.id());
            return balance == null ? view(projected(e, typeId, policy, year), false) : view(balance, true);
        }));
    }

    private static LeaveBalance projected(EmployeeRef employee, long typeId, LeavePolicy policy, int year) {
        return LeaveBalance.open(employee.id(), typeId, year, policy.entitledDays(employee.hireDate(), year));
    }

    private BalanceView view(LeaveBalance b, boolean opened) {
        LocalDate at = referenceDate(b.getBalanceYear());
        return new BalanceView(b.getBalanceYear(), opened, b.getEntitledDays(), b.getCarriedDays(),
                b.carriedRemaining(), b.getCarryExpireOn(), b.getCarriedOutDays(), b.getUsedDays(),
                b.getPendingDays(), b.availableOn(at), at);
    }

    private LocalDate referenceDate(int year) {
        LocalDate today = LocalDate.now(clock);
        if (today.getYear() == year) {
            return today;
        }
        return today.getYear() < year ? LocalDate.of(year, 1, 1) : LocalDate.of(year, 12, 31);
    }

    private static SortedMap<Integer, List<LeaveDay>> byYear(Collection<LeaveDay> days) {
        return days.stream().collect(Collectors.groupingBy(d -> d.date().getYear(), TreeMap::new,
                Collectors.toList()));
    }

    private EmployeeRef employee(long companyId, long employeeId) {
        EmployeeRef employee = employees.refs(companyId, List.of(employeeId)).get(employeeId);
        if (employee == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "EMPLOYEE_NOT_FOUND", "Không tìm thấy nhân viên.");
        }
        return employee;
    }

    private long annualTypeId(long companyId) {
        return types.findByCompanyIdAndCode(companyId, LeaveType.ANNUAL).map(LeaveType::getId)
                .orElseThrow(() -> new IllegalStateException("Công ty " + companyId + " thiếu loại nghỉ ANNUAL"));
    }

    private LeavePolicy policy(long companyId, int year) {
        LeaveChecks.year(year);
        return policies.findFirstByCompanyIdAndEffectiveFromYearLessThanEqualOrderByEffectiveFromYearDesc(
                        companyId, year)
                .orElseThrow(() -> new IllegalStateException(
                        "Công ty " + companyId + " chưa có chính sách phép cho năm " + year));
    }

    private int yearOrCurrent(Integer year) {
        int value = year == null ? LocalDate.now(clock).getYear() : year;
        LeaveChecks.year(value);
        return value;
    }

    private static Map<String, Object> snapshot(LeaveBalance b) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("employeeId", b.getEmployeeId());
        value.put("year", b.getBalanceYear());
        value.put("entitledDays", b.getEntitledDays());
        value.put("carriedDays", b.getCarriedDays());
        value.put("carryExpireOn", b.getCarryExpireOn() == null ? null : b.getCarryExpireOn().toString());
        value.put("carriedOutDays", b.getCarriedOutDays());
        value.put("usedDays", b.getUsedDays());
        value.put("pendingDays", b.getPendingDays());
        return value;
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}
