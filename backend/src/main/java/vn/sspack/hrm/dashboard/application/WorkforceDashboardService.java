package vn.sspack.hrm.dashboard.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.sspack.hrm.dashboard.domain.TurnoverRate;
import vn.sspack.hrm.employee.application.EmployeeScopeService;
import vn.sspack.hrm.employee.application.WorkforceStatsService;
import vn.sspack.hrm.employee.application.WorkforceStatsService.GroupCount;
import vn.sspack.hrm.employee.application.WorkforceStatsService.Movements;
import vn.sspack.hrm.employee.application.WorkforceStatsService.Structure;
import vn.sspack.hrm.org.application.OrgDirectory;
import vn.sspack.hrm.org.application.OrgDirectory.DepartmentRef;
import vn.sspack.hrm.shared.error.ApiException;

/**
 * Chỉ số và cơ cấu nhân sự (DSH-01, DSH-02) trong phạm vi dữ liệu của người xem. Định nghĩa số liệu: xem
 * {@link WorkforceStatsService} và {@link TurnoverRate}.
 */
@Service
public class WorkforceDashboardService {

    static final int MAX_MONTHS = 36;

    /** @param turnoverRate đơn vị %, null khi không có cơ sở để tính */
    public record TrendMonth(YearMonth month, LocalDate asOf, long headcount, long hires, long leavers,
                             BigDecimal turnoverRate) {
    }

    public record WorkforceTrend(List<TrendMonth> months, long unresolvedLeavers) {
    }

    public record DepartmentCount(long departmentId, String name, long employees) {
    }

    public record WorkforceStructure(LocalDate asOf, long total, List<DepartmentCount> byDepartment,
                                     List<GroupCount> byGender, List<GroupCount> byAge, List<GroupCount> byTenure,
                                     List<GroupCount> byContractType) {
    }

    private final WorkforceStatsService stats;
    private final EmployeeScopeService scopes;
    private final OrgDirectory org;

    public WorkforceDashboardService(WorkforceStatsService stats, EmployeeScopeService scopes, OrgDirectory org) {
        this.stats = stats;
        this.scopes = scopes;
        this.org = org;
    }

    @Transactional(readOnly = true)
    public WorkforceTrend trend(long companyId, long userId, int months) {
        if (months < 1 || months > MAX_MONTHS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "DASHBOARD_MONTHS_INVALID",
                    "Số tháng phải từ 1 đến " + MAX_MONTHS + ".");
        }
        Movements movements = stats.movements(companyId, scopes.scopeOf(companyId, userId), months);
        return new WorkforceTrend(movements.months().stream()
                .map(m -> new TrendMonth(m.month(), m.asOf(), m.closing(), m.hires(), m.leavers(),
                        TurnoverRate.of(m.leavers(), m.opening(), m.closing())))
                .toList(), movements.unresolvedLeavers());
    }

    /** Phòng ban đông người đứng trước; cùng số thì theo tên. */
    @Transactional(readOnly = true)
    public WorkforceStructure structure(long companyId, long userId) {
        Structure s = stats.structure(companyId, scopes.scopeOf(companyId, userId));
        Map<Long, DepartmentRef> departments = org.departments(companyId, s.byDepartment().keySet());
        List<DepartmentCount> byDepartment = s.byDepartment().entrySet().stream()
                .map(e -> new DepartmentCount(e.getKey(), departments.get(e.getKey()).name(), e.getValue()))
                .sorted(Comparator.comparingLong(DepartmentCount::employees).reversed()
                        .thenComparing(DepartmentCount::name))
                .toList();
        return new WorkforceStructure(s.asOf(), s.total(), byDepartment, s.byGender(), s.byAge(), s.byTenure(),
                s.byContractType());
    }
}
