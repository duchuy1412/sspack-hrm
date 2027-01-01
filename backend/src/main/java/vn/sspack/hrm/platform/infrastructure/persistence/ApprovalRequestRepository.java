package vn.sspack.hrm.platform.infrastructure.persistence;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import vn.sspack.hrm.platform.application.approval.ApprovalRequestType;
import vn.sspack.hrm.platform.domain.approval.ApprovalRequest;

public interface ApprovalRequestRepository extends JpaRepository<ApprovalRequest, Long> {

    /** Phiếu mới nhất của đối tượng: gửi lại sau khi bị từ chối hoặc rút tạo phiếu mới. */
    Optional<ApprovalRequest> findFirstByCompanyIdAndRequestTypeAndReferenceIdOrderByIdDesc(
            Long companyId, ApprovalRequestType requestType, Long referenceId);

    /** Phiếu đang chờ đúng người này duyệt ở cấp hiện tại, cũ nhất trước. */
    @Query("""
            select r from ApprovalRequest r join r.approvers a
            where a.userId = :userId and a.stepOrder = r.currentStep
              and r.companyId = :companyId and r.requestType = :type
              and r.status = vn.sspack.hrm.platform.domain.approval.ApprovalStatus.PENDING
            order by r.createdAt, r.id
            """)
    List<ApprovalRequest> findPendingFor(@Param("companyId") Long companyId, @Param("userId") Long userId,
                                         @Param("type") ApprovalRequestType type);
}
