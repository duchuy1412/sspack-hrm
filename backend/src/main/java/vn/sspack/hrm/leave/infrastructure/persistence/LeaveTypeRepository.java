package vn.sspack.hrm.leave.infrastructure.persistence;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import vn.sspack.hrm.leave.domain.LeaveType;

public interface LeaveTypeRepository extends JpaRepository<LeaveType, Long> {

    /** Theo thứ tự tạo: 5 loại mặc định đứng trước, Phép năm đầu tiên. */
    List<LeaveType> findByCompanyIdOrderByIdAsc(Long companyId);

    Optional<LeaveType> findByIdAndCompanyId(Long id, Long companyId);

    Optional<LeaveType> findByCompanyIdAndCode(Long companyId, String code);

    boolean existsByCompanyIdAndCode(Long companyId, String code);

    @Query(value = "SELECT EXISTS (SELECT 1 FROM hrm.leave_requests WHERE leave_type_id = :id)", nativeQuery = true)
    boolean hasRequests(@Param("id") Long id);
}
