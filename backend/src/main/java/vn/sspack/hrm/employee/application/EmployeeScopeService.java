package vn.sspack.hrm.employee.application;

import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Điểm vào công khai để module khác lọc dữ liệu gắn với nhân viên (đơn nghỉ, dashboard) theo đúng phạm vi mà
 * người xem có trên hồ sơ nhân viên. Cùng một quy tắc với danh sách nhân viên ({@link EmployeeAccess}).
 */
@Service
public class EmployeeScopeService {

    /**
     * @param all            thấy cả công ty
     * @param departmentIds  phòng ban được thấy khi không phải {@code all}
     * @param selfEmployeeId hồ sơ của người xem, luôn được thấy; null nếu tài khoản không gắn hồ sơ
     */
    public record EmployeeScope(boolean all, Set<Long> departmentIds, Long selfEmployeeId) {

        public boolean covers(long employeeId, Long departmentId) {
            return all || (departmentId != null && departmentIds.contains(departmentId))
                    || (selfEmployeeId != null && selfEmployeeId == employeeId);
        }
    }

    private final EmployeeAccess access;

    EmployeeScopeService(EmployeeAccess access) {
        this.access = access;
    }

    @Transactional(readOnly = true)
    public EmployeeScope scopeOf(long companyId, long userId) {
        EmployeeAccess.Visibility v = access.resolve(companyId, userId);
        return new EmployeeScope(v.all(), v.departmentIds(), v.selfId());
    }
}
