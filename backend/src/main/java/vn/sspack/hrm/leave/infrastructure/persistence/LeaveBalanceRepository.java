package vn.sspack.hrm.leave.infrastructure.persistence;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import vn.sspack.hrm.leave.domain.LeaveBalance;

public interface LeaveBalanceRepository extends JpaRepository<LeaveBalance, Long> {

    List<LeaveBalance> findByLeaveTypeIdAndBalanceYearAndEmployeeIdIn(Long leaveTypeId, int year,
                                                                      Collection<Long> employeeIds);

    /**
     * Tạo quỹ nếu chưa có; trả 1 nếu vừa tạo. Dùng ON CONFLICT để hai đơn đầu tiên của cùng một người gửi cùng
     * lúc không làm hỏng transaction vì trùng khóa.
     */
    @Modifying
    @Query(value = """
            INSERT INTO hrm.leave_balances (employee_id, leave_type_id, year, entitled_days)
            VALUES (:employeeId, :leaveTypeId, :year, :entitledDays)
            ON CONFLICT (employee_id, leave_type_id, year) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("employeeId") Long employeeId, @Param("leaveTypeId") Long leaveTypeId,
                       @Param("year") int year, @Param("entitledDays") BigDecimal entitledDays);

    /** Khóa dòng quỹ trước khi giữ, trả, trừ, chuyển phép để hai đơn cùng lúc không tiêu cùng một ngày. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select b from LeaveBalance b
            where b.employeeId = :employeeId and b.leaveTypeId = :leaveTypeId and b.balanceYear = :year
            """)
    Optional<LeaveBalance> findForUpdate(@Param("employeeId") Long employeeId,
                                         @Param("leaveTypeId") Long leaveTypeId, @Param("year") int year);

    /** Khóa các quỹ mà một đơn đã giữ phép, theo năm tăng dần (cùng thứ tự với lúc giữ). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select b from LeaveBalance b
            where b.id in (select t.balanceId from LeaveBalanceTransaction t where t.leaveRequestId = :requestId)
            order by b.balanceYear
            """)
    List<LeaveBalance> findByRequestForUpdate(@Param("requestId") Long requestId);
}
