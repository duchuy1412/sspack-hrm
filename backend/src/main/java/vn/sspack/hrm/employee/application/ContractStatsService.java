package vn.sspack.hrm.employee.application;

import java.time.Clock;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.sspack.hrm.employee.application.EmployeeScopeService.EmployeeScope;
import vn.sspack.hrm.employee.domain.ContractType;
import vn.sspack.hrm.employee.infrastructure.persistence.ContractRepository;

/**
 * Điểm vào công khai để module khác (dashboard, DSH-02) lấy cơ cấu nhân sự theo loại hợp đồng. Chỉ có số đếm,
 * không có lương hay danh tính.
 */
@Service
public class ContractStatsService {

    /**
     * Số nhân viên đang làm việc (thử việc, chính thức, nghỉ dài hạn) theo loại hợp đồng đang hiệu lực hôm nay.
     *
     * @param none chưa có hợp đồng hiệu lực: chưa lập, mới là nháp, chưa tới ngày bắt đầu, đã hết hạn hoặc
     *             đã chấm dứt
     */
    public record ContractTypeCounts(long probation, long fixedTerm, long indefinite, long none) {

        public long total() {
            return probation + fixedTerm + indefinite + none;
        }
    }

    private final ContractRepository contracts;
    private final Clock clock;

    public ContractStatsService(ContractRepository contracts, Clock clock) {
        this.contracts = contracts;
        this.clock = clock;
    }

    /** Đếm trong phạm vi {@code scope} (lấy từ {@link EmployeeScopeService#scopeOf}). */
    @Transactional(readOnly = true)
    public ContractTypeCounts countByCurrentType(long companyId, EmployeeScope scope) {
        Map<ContractType, Long> byType = new EnumMap<>(ContractType.class);
        long none = 0;
        for (ContractRepository.TypeCount row : contracts.countWorkingByCurrentType(companyId, LocalDate.now(clock),
                scope.all(), scope.departmentIds(), scope.selfEmployeeId())) {
            if (row.type() == null) {
                none = row.employees();
            } else {
                byType.put(row.type(), row.employees());
            }
        }
        return new ContractTypeCounts(byType.getOrDefault(ContractType.PROBATION, 0L),
                byType.getOrDefault(ContractType.FIXED_TERM, 0L),
                byType.getOrDefault(ContractType.INDEFINITE, 0L), none);
    }
}
