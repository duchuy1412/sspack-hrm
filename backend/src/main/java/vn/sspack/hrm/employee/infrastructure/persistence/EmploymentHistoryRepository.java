package vn.sspack.hrm.employee.infrastructure.persistence;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import vn.sspack.hrm.employee.domain.EmploymentHistory;

/** Bảng chỉ thêm dòng: cố ý không có thao tác sửa, xóa. */
public interface EmploymentHistoryRepository extends Repository<EmploymentHistory, Long> {

    EmploymentHistory save(EmploymentHistory history);

    /** Mới nhất trước; cùng ngày thì dòng ghi sau đứng trước. */
    List<EmploymentHistory> findByEmployeeIdOrderByEffectiveDateDescIdDesc(Long employeeId);

    /** Đã có lần đổi phòng ban (điều chuyển, hoặc bổ nhiệm kèm phòng ban) hiệu lực sau {@code date}. */
    @Query("""
            SELECT count(h) > 0 FROM EmploymentHistory h
            WHERE h.employeeId = :employeeId AND h.type <> EmploymentEventType.HIRE
              AND h.departmentId IS NOT NULL AND h.effectiveDate > :date
            """)
    boolean departmentChangedAfter(@Param("employeeId") Long employeeId, @Param("date") LocalDate date);

    /** Đã có lần bổ nhiệm chức danh hiệu lực sau {@code date}. */
    @Query("""
            SELECT count(h) > 0 FROM EmploymentHistory h
            WHERE h.employeeId = :employeeId AND h.type <> EmploymentEventType.HIRE
              AND h.positionId IS NOT NULL AND h.effectiveDate > :date
            """)
    boolean positionChangedAfter(@Param("employeeId") Long employeeId, @Param("date") LocalDate date);
}
