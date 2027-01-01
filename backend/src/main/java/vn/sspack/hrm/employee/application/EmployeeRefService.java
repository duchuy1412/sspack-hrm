package vn.sspack.hrm.employee.application;

import java.time.LocalDate;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.sspack.hrm.employee.domain.Employee;
import vn.sspack.hrm.employee.domain.EmployeeStatus;
import vn.sspack.hrm.employee.infrastructure.persistence.EmployeeRepository;

/**
 * Điểm vào công khai của module employee để module khác tra thông tin tối thiểu của nhân viên theo mã
 * (ORG-04: trưởng đơn vị, người duyệt). Không phụ thuộc module khác.
 */
@Service
public class EmployeeRefService {

    /** Tham chiếu nhân viên; {@code working}: đang làm việc (thử việc, chính thức, nghỉ dài hạn). */
    public record EmployeeRef(Long id, String code, String fullName, Long departmentId, Long userId,
                              LocalDate hireDate, boolean working) {
    }

    private final EmployeeRepository employees;

    public EmployeeRefService(EmployeeRepository employees) {
        this.employees = employees;
    }

    /** Tham chiếu theo mã nhân viên; mã không thuộc công ty bị bỏ qua. */
    @Transactional(readOnly = true)
    public Map<Long, EmployeeRef> refs(long companyId, Collection<Long> ids) {
        Map<Long, EmployeeRef> result = new LinkedHashMap<>();
        if (ids.isEmpty()) {
            return result;
        }
        employees.findByCompanyIdAndIdIn(companyId, new HashSet<>(ids)).forEach(e -> result.put(e.getId(), toRef(e)));
        return result;
    }

    /** Hồ sơ gắn với tài khoản; rỗng nếu tài khoản không có hồ sơ (vd quản trị hệ thống). */
    @Transactional(readOnly = true)
    public Optional<EmployeeRef> byUser(long companyId, long userId) {
        return employees.findByCompanyIdAndUserId(companyId, userId).map(EmployeeRefService::toRef);
    }

    /** Tham chiếu theo mã tài khoản (khóa của map là mã tài khoản); tài khoản không có hồ sơ bị bỏ qua. */
    @Transactional(readOnly = true)
    public Map<Long, EmployeeRef> refsByUsers(long companyId, Collection<Long> userIds) {
        Map<Long, EmployeeRef> result = new LinkedHashMap<>();
        if (!userIds.isEmpty()) {
            employees.findByCompanyIdAndUserIdIn(companyId, new HashSet<>(userIds))
                    .forEach(e -> result.put(e.getUserId(), toRef(e)));
        }
        return result;
    }

    /** Mọi nhân viên đang làm việc của công ty (vd cấp phép đầu năm). */
    @Transactional(readOnly = true)
    public List<EmployeeRef> working(long companyId) {
        return employees.findByCompanyIdAndStatusIn(companyId, EmployeeStatus.WORKING).stream()
                .map(EmployeeRefService::toRef).toList();
    }

    /** Quản lý trực tiếp của nhân viên (PLT-06); rỗng nếu chưa khai báo. Người gọi tự xét {@code working}. */
    @Transactional(readOnly = true)
    public Optional<EmployeeRef> directManager(long companyId, long employeeId) {
        return employees.findManagerOf(companyId, employeeId).map(EmployeeRefService::toRef);
    }

    private static EmployeeRef toRef(Employee e) {
        return new EmployeeRef(e.getId(), e.getCode(), e.getFullName(), e.getDepartmentId(), e.getUserId(),
                e.getHireDate(), EmployeeStatus.WORKING.contains(e.getStatus()));
    }
}
