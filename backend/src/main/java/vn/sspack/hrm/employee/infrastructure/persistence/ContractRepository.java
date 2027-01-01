package vn.sspack.hrm.employee.infrastructure.persistence;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import vn.sspack.hrm.employee.domain.Contract;
import vn.sspack.hrm.employee.domain.ContractType;

/** Cột {@code status} của hợp đồng hết hạn vẫn là ACTIVE, nên truy vấn "đang hiệu lực" luôn so cả ngày. */
public interface ContractRepository extends JpaRepository<Contract, Long> {

    /** Hợp đồng sắp hết hạn kèm thông tin công việc của nhân viên; không có lương. */
    record ExpiringRow(Long contractId, String contractNo, ContractType type, LocalDate endDate, Long employeeId,
                       String employeeCode, String employeeName, Long departmentId) {
    }

    /** Số nhân viên theo loại hợp đồng hiện hành; {@code type} null là chưa có hợp đồng hiệu lực. */
    record TypeCount(ContractType type, long employees) {
    }

    Optional<Contract> findByIdAndCompanyId(Long id, Long companyId);

    List<Contract> findByCompanyIdAndEmployeeIdOrderByStartDateDescIdDesc(Long companyId, Long employeeId);

    boolean existsByCompanyIdAndContractNo(Long companyId, String contractNo);

    boolean existsByCompanyIdAndContractNoAndIdNot(Long companyId, String contractNo, Long id);

    /** Có hợp đồng ACTIVE khác của nhân viên chồng khoảng ngày của hợp đồng {@code id}. */
    @Query("""
            SELECT count(other) > 0 FROM Contract c JOIN Contract other ON other.employeeId = c.employeeId
            WHERE c.id = :id AND other.id <> c.id AND other.status = ContractStatus.ACTIVE
              AND (other.endDate IS NULL OR other.endDate >= c.startDate)
              AND (c.endDate IS NULL OR c.endDate >= other.startDate)
            """)
    boolean overlapsActive(@Param("id") Long id);

    @Query("""
            SELECT new vn.sspack.hrm.employee.infrastructure.persistence.ContractRepository$ExpiringRow(
                c.id, c.contractNo, c.type, c.endDate, e.id, e.code, e.fullName, e.departmentId)
            FROM Contract c JOIN Employee e ON e.id = c.employeeId
            WHERE c.companyId = :companyId AND c.status = ContractStatus.ACTIVE
              AND c.endDate BETWEEN :from AND :to
              AND (:all = true OR e.departmentId IN :departmentIds OR e.id = :selfId)
            ORDER BY c.endDate, e.code, c.id
            """)
    Page<ExpiringRow> findExpiring(@Param("companyId") long companyId, @Param("from") LocalDate from,
                                   @Param("to") LocalDate to, @Param("all") boolean all,
                                   @Param("departmentIds") Collection<Long> departmentIds,
                                   @Param("selfId") Long selfId, Pageable pageable);

    @Query("""
            SELECT new vn.sspack.hrm.employee.infrastructure.persistence.ContractRepository$TypeCount(
                c.type, count(e.id))
            FROM Employee e LEFT JOIN Contract c ON c.employeeId = e.id AND c.status = ContractStatus.ACTIVE
                AND c.startDate <= :today AND (c.endDate IS NULL OR c.endDate >= :today)
            WHERE e.companyId = :companyId
              AND e.status IN (EmployeeStatus.PROBATION, EmployeeStatus.ACTIVE, EmployeeStatus.ON_LEAVE)
              AND (:all = true OR e.departmentId IN :departmentIds OR e.id = :selfId)
            GROUP BY c.type
            """)
    List<TypeCount> countWorkingByCurrentType(@Param("companyId") long companyId, @Param("today") LocalDate today,
                                              @Param("all") boolean all,
                                              @Param("departmentIds") Collection<Long> departmentIds,
                                              @Param("selfId") Long selfId);
}
