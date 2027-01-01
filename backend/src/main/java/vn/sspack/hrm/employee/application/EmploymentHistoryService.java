package vn.sspack.hrm.employee.application;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.sspack.hrm.employee.application.EmployeeAccess.Visibility;
import vn.sspack.hrm.employee.application.EmployeeService.Viewer;
import vn.sspack.hrm.employee.domain.Employee;
import vn.sspack.hrm.employee.domain.EmploymentEventType;
import vn.sspack.hrm.employee.domain.EmploymentHistory;
import vn.sspack.hrm.employee.domain.EmploymentHistory.Event;
import vn.sspack.hrm.employee.infrastructure.persistence.EmployeeRepository;
import vn.sspack.hrm.employee.infrastructure.persistence.EmploymentHistoryRepository;
import vn.sspack.hrm.org.application.OrgDirectory;
import vn.sspack.hrm.org.application.OrgDirectory.DepartmentRef;
import vn.sspack.hrm.org.application.OrgDirectory.PositionRef;
import vn.sspack.hrm.platform.application.audit.AuditEntity;
import vn.sspack.hrm.platform.application.audit.AuditLogService;
import vn.sspack.hrm.platform.application.audit.AuditLogService.Action;
import vn.sspack.hrm.shared.api.RequestActor;

/**
 * EMP-03: quá trình công tác (điều chuyển, bổ nhiệm, điều chỉnh lương). Lịch sử chỉ thêm dòng.
 *
 * <p>Ai thấy hồ sơ thì thấy quá trình công tác, trừ dòng điều chỉnh lương: chỉ người xem được hợp đồng
 * ({@code employee:manage} trong phạm vi, hoặc chính chủ) mới thấy.
 */
@Service
public class EmploymentHistoryService {

    private final EmploymentHistoryRepository histories;
    private final EmploymentHistoryRecorder recorder;
    private final EmployeeRepository employees;
    private final EmployeeAccess access;
    private final OrgDirectory org;
    private final AuditLogService audit;
    private final Clock clock;

    public EmploymentHistoryService(EmploymentHistoryRepository histories, EmploymentHistoryRecorder recorder,
                                    EmployeeRepository employees, EmployeeAccess access, OrgDirectory org,
                                    AuditLogService audit, Clock clock) {
        this.histories = histories;
        this.recorder = recorder;
        this.employees = employees;
        this.access = access;
        this.org = org;
        this.audit = audit;
        this.clock = clock;
    }

    /** Phòng ban, chức danh null nghĩa là sự kiện không đổi (hoặc không có dữ liệu, với dòng vào làm cũ). */
    public record HistoryView(Long id, EmploymentEventType type, LocalDate effectiveDate, Long departmentId,
                              String departmentName, Long positionId, String positionName, String decisionNo,
                              String note, OffsetDateTime createdAt) {
    }

    /** @param profileUpdated phòng ban hoặc chức danh hiện tại của hồ sơ đã đổi theo sự kiện */
    public record RecordResult(HistoryView entry, boolean profileUpdated) {
    }

    /** Mới nhất trước. */
    @Transactional(readOnly = true)
    public List<HistoryView> list(Viewer viewer, long employeeId) {
        Visibility visibility = access.resolve(viewer.companyId(), viewer.userId());
        Employee employee = employees.findByIdAndCompanyId(employeeId, viewer.companyId())
                .filter(visibility::covers)
                .orElseThrow(EmployeeService::notFound);
        boolean salaryVisible = viewer.canManage() || visibility.isSelf(employee);
        return views(viewer.companyId(), histories.findByEmployeeIdOrderByEffectiveDateDescIdDesc(employeeId).stream()
                .filter(h -> salaryVisible || h.getType() != EmploymentEventType.SALARY_CHANGE)
                .toList());
    }

    /**
     * Ghi một sự kiện (controller yêu cầu {@code employee:manage}) và cập nhật phòng ban, chức danh hiện tại của
     * hồ sơ trong cùng transaction. Ghi bù một sự kiện cũ thì không đè giá trị do sự kiện có ngày hiệu lực muộn
     * hơn đặt; khi đó phòng ban, chức danh đã ngừng hoạt động vẫn ghi được.
     *
     * @param version phiên bản hồ sơ người ghi đang thấy
     */
    @Transactional
    public RecordResult record(RequestActor actor, long employeeId, int version, Event event) {
        long companyId = actor.companyId();
        Visibility visibility = access.resolve(companyId, actor.userId());
        // Khóa phòng ban trước hồ sơ, cùng thứ tự với EmployeeService.update, để không khóa chéo nhau.
        Optional<DepartmentRef> lockedDepartment = event.departmentId() == null ? Optional.empty()
                : org.lockDepartment(companyId, event.departmentId());
        Employee employee = employees.findForUpdate(employeeId, companyId)
                .filter(visibility::covers)
                .orElseThrow(EmployeeService::notFound);
        EmployeeService.requireVersion(employee, version);
        OffsetDateTime now = OffsetDateTime.now(clock);
        EmploymentHistory entry = EmploymentHistory.record(employee, event, LocalDate.now(clock), actor.userId(),
                now);
        DepartmentRef department = event.departmentId() == null ? null
                : EmployeeService.requireDepartment(lockedDepartment, visibility);
        PositionRef position = event.positionId() == null ? null
                : EmployeeService.requirePosition(org.position(companyId, event.positionId()));

        boolean applyDepartment = department != null
                && !histories.departmentChangedAfter(employeeId, event.effectiveDate());
        boolean applyPosition = position != null
                && !histories.positionChangedAfter(employeeId, event.effectiveDate());
        Map<String, Object> before = EmployeeService.snapshot(employee);
        boolean changed = false;
        if (applyDepartment) {
            changed = employee.moveTo(department.id(), department.active(), actor.userId(), now);
        }
        if (applyPosition) {
            changed |= employee.appointTo(position.id(), position.active(), actor.userId(), now);
        }
        if (changed) {
            employees.saveAndFlush(employee);
            audit.record(companyId, actor.userId(), Action.UPDATE, AuditEntity.EMPLOYEES, employeeId, before,
                    EmployeeService.snapshot(employee), actor.ipAddress());
        }
        return new RecordResult(views(companyId, List.of(recorder.append(actor, entry))).getFirst(), changed);
    }

    /** Tên phòng ban, chức danh lấy cả khi đã ngừng hoạt động. */
    private List<HistoryView> views(long companyId, List<EmploymentHistory> entries) {
        Map<Long, DepartmentRef> departments = org.departments(companyId,
                ids(entries, EmploymentHistory::getDepartmentId));
        Map<Long, PositionRef> positions = org.positions(companyId, ids(entries, EmploymentHistory::getPositionId));
        return entries.stream().map(h -> {
            DepartmentRef department = h.getDepartmentId() == null ? null : departments.get(h.getDepartmentId());
            PositionRef position = h.getPositionId() == null ? null : positions.get(h.getPositionId());
            return new HistoryView(h.getId(), h.getType(), h.getEffectiveDate(), h.getDepartmentId(),
                    department == null ? null : department.name(), h.getPositionId(),
                    position == null ? null : position.name(), h.getDecisionNo(), h.getNote(), h.getCreatedAt());
        }).toList();
    }

    private static List<Long> ids(List<EmploymentHistory> entries, Function<EmploymentHistory, Long> field) {
        return entries.stream().map(field).filter(Objects::nonNull).distinct().collect(Collectors.toList());
    }
}
