package vn.sspack.hrm.leave.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import vn.sspack.hrm.employee.application.EmployeeRefService;
import vn.sspack.hrm.employee.application.EmployeeRefService.EmployeeRef;
import vn.sspack.hrm.leave.domain.DayPart;
import vn.sspack.hrm.leave.domain.LeaveRequest;
import vn.sspack.hrm.leave.domain.LeaveRequestStatus;
import vn.sspack.hrm.leave.domain.LeaveType;
import vn.sspack.hrm.leave.infrastructure.persistence.LeaveTypeRepository;
import vn.sspack.hrm.org.application.OrgDirectory;
import vn.sspack.hrm.org.application.OrgDirectory.DepartmentRef;
import vn.sspack.hrm.platform.application.approval.ApprovalGateway.Decision;
import vn.sspack.hrm.platform.application.approval.ApprovalGateway.StepProgress;

/** Ghép đơn nghỉ với tên nhân viên, phòng ban, loại nghỉ và người duyệt; tra theo lô để không truy vấn từng dòng. */
@Component
public class LeaveRequestViews {

    /** @param reason lý do nghỉ, có thể nhạy cảm; null ở danh sách theo phạm vi */
    public record LeaveRequestView(Long id, Long employeeId, String employeeCode, String employeeName,
                                   String departmentName, Long leaveTypeId, String leaveTypeName,
                                   boolean deductBalance, LocalDate startDate, DayPart startHalf, LocalDate endDate,
                                   DayPart endHalf, BigDecimal totalDays, String reason, LeaveRequestStatus status,
                                   OffsetDateTime createdAt) {

        LeaveRequestView withoutReason() {
            return new LeaveRequestView(id, employeeId, employeeCode, employeeName, departmentName, leaveTypeId,
                    leaveTypeName, deductBalance, startDate, startHalf, endDate, endHalf, totalDays, null, status,
                    createdAt);
        }
    }

    /**
     * Một cấp duyệt. Tên lấy từ hồ sơ nhân viên; tài khoản không có hồ sơ thì không có tên.
     *
     * @param approverNames rỗng khi cấp chưa tới lượt
     * @param decision      null khi chưa quyết định
     */
    public record StepView(int step, List<String> approverNames, Decision decision, String decidedByName,
                           String comment, OffsetDateTime decidedAt) {
    }

    private final EmployeeRefService employees;
    private final OrgDirectory org;
    private final LeaveTypeRepository types;

    LeaveRequestViews(EmployeeRefService employees, OrgDirectory org, LeaveTypeRepository types) {
        this.employees = employees;
        this.org = org;
        this.types = types;
    }

    List<LeaveRequestView> of(long companyId, Collection<LeaveRequest> requests) {
        Map<Long, EmployeeRef> people = employees.refs(companyId,
                requests.stream().map(LeaveRequest::getEmployeeId).collect(Collectors.toSet()));
        Map<Long, DepartmentRef> departments = org.departments(companyId, people.values().stream()
                .map(EmployeeRef::departmentId).filter(Objects::nonNull).collect(Collectors.toSet()));
        Map<Long, LeaveType> typesById = types.findAllById(
                        requests.stream().map(LeaveRequest::getLeaveTypeId).collect(Collectors.toSet())).stream()
                .collect(Collectors.toMap(LeaveType::getId, Function.identity()));
        return requests.stream().map(r -> {
            EmployeeRef person = people.get(r.getEmployeeId());
            DepartmentRef department = departments.get(person.departmentId());
            LeaveType type = typesById.get(r.getLeaveTypeId());
            return new LeaveRequestView(r.getId(), person.id(), person.code(), person.fullName(),
                    department == null ? null : department.name(), type.getId(), type.getName(),
                    type.isDeductBalance(), r.getStartDate(), r.getStartHalf(), r.getEndDate(), r.getEndHalf(),
                    r.getTotalDays(), r.getReason(), r.getStatus(), r.getCreatedAt());
        }).toList();
    }

    List<StepView> steps(long companyId, List<StepProgress> progress) {
        Set<Long> userIds = new HashSet<>();
        progress.forEach(p -> {
            userIds.addAll(p.approverUserIds());
            if (p.decidedByUserId() != null) {
                userIds.add(p.decidedByUserId());
            }
        });
        Map<Long, EmployeeRef> people = employees.refsByUsers(companyId, userIds);
        return progress.stream().map(p -> new StepView(p.step(),
                p.approverUserIds().stream().map(people::get).filter(Objects::nonNull).map(EmployeeRef::fullName)
                        .sorted().toList(),
                p.decision(),
                p.decidedByUserId() == null || !people.containsKey(p.decidedByUserId()) ? null
                        : people.get(p.decidedByUserId()).fullName(),
                p.comment(), p.decidedAt())).toList();
    }
}
