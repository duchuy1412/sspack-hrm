package vn.sspack.hrm.leave.infrastructure.persistence;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import vn.sspack.hrm.leave.domain.LeaveRequest;
import vn.sspack.hrm.leave.domain.LeaveRequestStatus;

public interface LeaveRequestRepository extends JpaRepository<LeaveRequest, Long> {

    Optional<LeaveRequest> findByIdAndCompanyId(Long id, Long companyId);

    List<LeaveRequest> findByCompanyIdAndIdIn(Long companyId, Collection<Long> ids);

    /**
     * Xếp hàng các lượt gửi đơn của cùng một nhân viên tới hết transaction. Không có khóa này, hai đơn chồng ngày
     * gửi cùng lúc (bấm đúp) có thể chờ lẫn nhau ở ràng buộc loại trừ và một bên nhận lỗi deadlock thay vì báo trùng.
     */
    @Query(value = "SELECT count(*) FROM pg_advisory_xact_lock(hashtextextended('leave_requests:' || :employeeId, 0))",
            nativeQuery = true)
    long lockEmployee(@Param("employeeId") long employeeId);

    @Query("""
            select count(r) > 0 from LeaveRequest r
            where r.employeeId = :employeeId and r.status in :statuses
              and r.startDate <= :endDate and r.endDate >= :startDate
            """)
    boolean overlaps(@Param("employeeId") long employeeId, @Param("startDate") LocalDate startDate,
                     @Param("endDate") LocalDate endDate,
                     @Param("statuses") Collection<LeaveRequestStatus> statuses);

    /** @param employeeIds chỉ dùng khi {@code all} là false; không được rỗng */
    @Query("""
            select r from LeaveRequest r
            where r.companyId = :companyId
              and (:status is null or r.status = :status)
              and (:all = true or r.employeeId in :employeeIds)
            order by r.startDate desc, r.id desc
            """)
    Page<LeaveRequest> search(@Param("companyId") long companyId, @Param("status") LeaveRequestStatus status,
                              @Param("all") boolean all, @Param("employeeIds") Collection<Long> employeeIds,
                              Pageable pageable);
}
