package vn.sspack.hrm.employee.infrastructure.persistence;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import vn.sspack.hrm.employee.domain.Employee;
import vn.sspack.hrm.employee.domain.EmployeeStatus;

public interface EmployeeRepository extends JpaRepository<Employee, Long>, JpaSpecificationExecutor<Employee> {

    Optional<Employee> findByIdAndCompanyId(Long id, Long companyId);

    /** Khóa dòng hồ sơ để các sự kiện công tác của một người được ghi lần lượt (EMP-03). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Employee e where e.id = :id and e.companyId = :companyId")
    Optional<Employee> findForUpdate(@Param("id") Long id, @Param("companyId") Long companyId);

    Optional<Employee> findByCompanyIdAndUserId(Long companyId, Long userId);

    List<Employee> findByCompanyIdAndStatusIn(Long companyId, Collection<EmployeeStatus> statuses);

    List<Employee> findByCompanyIdAndIdIn(Long companyId, Collection<Long> ids);

    List<Employee> findByCompanyIdAndUserIdIn(Long companyId, Collection<Long> userIds);

    boolean existsByCompanyIdAndCode(Long companyId, String code);

    boolean existsByCompanyIdAndCodeAndIdNot(Long companyId, String code, Long id);

    /** Email công việc đã được lưu chữ thường nên so sánh bằng. */
    boolean existsByCompanyIdAndWorkEmail(Long companyId, String workEmail);

    boolean existsByCompanyIdAndWorkEmailAndIdNot(Long companyId, String workEmail, Long id);

    /** Số lớn nhất trong các mã dạng {@code <prefix><chữ số>}, 0 nếu chưa có. */
    @Query(value = """
            SELECT coalesce(max(substring(employee_code FROM char_length(:prefix) + 1)::bigint), 0)
            FROM hrm.employees
            WHERE company_id = :companyId AND employee_code ~ ('^' || :prefix || '[0-9]{1,15}$')
            """, nativeQuery = true)
    long maxNumericCode(@Param("companyId") Long companyId, @Param("prefix") String prefix);

    /** Hồ sơ của quản lý trực tiếp ({@code manager_id}); rỗng nếu chưa khai báo. */
    @Query(value = """
            SELECT m.* FROM hrm.employees e
            JOIN hrm.employees m ON m.id = e.manager_id AND m.company_id = e.company_id
            WHERE e.company_id = :companyId AND e.id = :employeeId
            """, nativeQuery = true)
    Optional<Employee> findManagerOf(@Param("companyId") Long companyId, @Param("employeeId") Long employeeId);
}
