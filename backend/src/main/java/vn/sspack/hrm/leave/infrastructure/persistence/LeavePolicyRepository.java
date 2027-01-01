package vn.sspack.hrm.leave.infrastructure.persistence;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import vn.sspack.hrm.leave.domain.LeavePolicy;

public interface LeavePolicyRepository extends JpaRepository<LeavePolicy, Long> {

    /** Chính sách áp dụng cho một năm: dòng có năm hiệu lực gần nhất không sau năm đó. */
    Optional<LeavePolicy> findFirstByCompanyIdAndEffectiveFromYearLessThanEqualOrderByEffectiveFromYearDesc(
            Long companyId, int year);
}
