package vn.sspack.hrm.platform.infrastructure.persistence;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import vn.sspack.hrm.platform.application.approval.ApprovalRequestType;
import vn.sspack.hrm.platform.domain.approval.ApprovalWorkflow;

public interface ApprovalWorkflowRepository extends JpaRepository<ApprovalWorkflow, Long> {

    @EntityGraph(attributePaths = "steps")
    List<ApprovalWorkflow> findByCompanyId(Long companyId);

    /** Nạp luồng và các cấp trong một câu truy vấn để không đọc lẫn cấu hình cũ với cấu hình mới. */
    @EntityGraph(attributePaths = "steps")
    Optional<ApprovalWorkflow> findByCompanyIdAndRequestType(Long companyId, ApprovalRequestType requestType);

    @Query("select count(w) > 0 from ApprovalWorkflow w join w.steps s where s.roleId = :roleId")
    boolean existsByApproverRole(@Param("roleId") Long roleId);
}
