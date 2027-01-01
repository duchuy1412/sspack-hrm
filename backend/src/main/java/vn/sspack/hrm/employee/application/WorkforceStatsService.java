package vn.sspack.hrm.employee.application;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.sspack.hrm.employee.application.EmployeeScopeService.EmployeeScope;
import vn.sspack.hrm.employee.domain.AgeBand;
import vn.sspack.hrm.employee.domain.ContractType;
import vn.sspack.hrm.employee.domain.EmploymentSpan;
import vn.sspack.hrm.employee.domain.Gender;
import vn.sspack.hrm.employee.domain.TenureBand;
import vn.sspack.hrm.employee.infrastructure.persistence.WorkforceStatsJdbcRepository;
import vn.sspack.hrm.employee.infrastructure.persistence.WorkforceStatsJdbcRepository.CurrentEmployee;

/**
 * Điểm vào công khai để module dashboard lấy số liệu nhân sự (DSH-01, DSH-02). Chỉ trả số đếm gộp trong phạm vi
 * {@link EmployeeScope} của người xem, không có danh tính hay lương.
 *
 * <p>"Nhân viên hiện tại" ở cả hai hàm là người đã đến ngày vào làm và còn ở trạng thái làm việc (thử việc, chính
 * thức, nghỉ dài hạn), nên {@link Structure#total} luôn bằng số cuối kỳ của tháng hiện tại. Cách xử lý ngày nghỉ:
 * xem {@link EmploymentSpan}.
 *
 * <p>Hạn chế: phạm vi của các tháng trước xét theo phòng ban HIỆN TẠI của nhân viên, vì chưa có quá trình công tác
 * (EMP-03). Người đã điều chuyển được tính cho phòng ban mới trong toàn bộ lịch sử.
 */
@Service
public class WorkforceStatsService {

    /** Khóa của nhóm thiếu thông tin trong mọi cơ cấu. */
    public static final String UNKNOWN = "UNKNOWN";

    /**
     * Biến động trong một tháng.
     *
     * @param asOf    ngày chốt số: cuối tháng, riêng tháng hiện tại là hôm nay
     * @param opening số nhân viên cuối tháng trước
     * @param closing số nhân viên tại {@code asOf} = {@code opening + hires - leavers}
     */
    public record MonthlyMovement(YearMonth month, LocalDate asOf, long opening, long closing, long hires,
                                  long leavers) {
    }

    /**
     * @param months            theo thứ tự thời gian, tháng cuối là tháng hiện tại
     * @param unresolvedLeavers hồ sơ đã nghỉ nhưng ngày nghỉ thiếu hoặc không hợp lệ, không có trong tháng nào
     */
    public record Movements(List<MonthlyMovement> months, long unresolvedLeavers) {
    }

    public record GroupCount(String key, long employees) {
    }

    /** Mỗi danh sách có đủ mọi nhóm (kể cả 0) theo thứ tự tự nhiên và cộng lại bằng {@code total}. */
    public record Structure(LocalDate asOf, long total, Map<Long, Long> byDepartment, List<GroupCount> byGender,
                            List<GroupCount> byAge, List<GroupCount> byTenure, List<GroupCount> byContractType) {
    }

    private final WorkforceStatsJdbcRepository repository;
    private final Clock clock;

    public WorkforceStatsService(WorkforceStatsJdbcRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** Biến động của {@code months} tháng gần nhất, gồm tháng hiện tại. */
    @Transactional(readOnly = true)
    public Movements movements(long companyId, EmployeeScope scope, int months) {
        LocalDate today = LocalDate.now(clock);
        Map<Boolean, List<EmploymentSpan>> spans = repository
                .spans(companyId, scope.all(), scope.departmentIds(), scope.selfEmployeeId()).stream()
                .collect(Collectors.partitioningBy(s -> s.isUnresolved(today)));
        List<EmploymentSpan> known = spans.get(false);

        List<MonthlyMovement> result = new ArrayList<>();
        YearMonth current = YearMonth.from(today);
        for (int i = months - 1; i >= 0; i--) {
            YearMonth month = current.minusMonths(i);
            LocalDate from = month.atDay(1);
            LocalDate asOf = i == 0 ? today : month.atEndOfMonth();
            result.add(new MonthlyMovement(month, asOf,
                    sum(known.stream().filter(s -> s.isEmployedOn(from.minusDays(1)))),
                    sum(known.stream().filter(s -> s.isEmployedOn(asOf))),
                    sum(known.stream().filter(s -> s.isHiredWithin(from, asOf))),
                    sum(known.stream().filter(s -> s.isLeftWithin(from, asOf)))));
        }
        return new Movements(List.copyOf(result), sum(spans.get(true).stream()));
    }

    /** Cơ cấu nhân viên hiện tại; phòng ban là phòng ban trực tiếp, không cộng dồn lên cấp trên. */
    @Transactional(readOnly = true)
    public Structure structure(long companyId, EmployeeScope scope) {
        LocalDate today = LocalDate.now(clock);
        List<CurrentEmployee> employees = repository.currentEmployees(companyId, today, scope.all(),
                scope.departmentIds(), scope.selfEmployeeId());
        return new Structure(today, employees.size(),
                employees.stream().collect(Collectors.groupingBy(CurrentEmployee::departmentId,
                        Collectors.counting())),
                count(employees, keysWithUnknown(Gender.values()), e -> nameOrUnknown(e.gender())),
                count(employees, keys(AgeBand.values()), e -> AgeBand.of(e.dateOfBirth(), today).name()),
                count(employees, keys(TenureBand.values()), e -> TenureBand.of(e.hireDate(), today).name()),
                count(employees, keysWithUnknown(ContractType.values()), e -> nameOrUnknown(e.contractType())));
    }

    private static long sum(Stream<EmploymentSpan> spans) {
        return spans.mapToLong(EmploymentSpan::employees).sum();
    }

    private static List<GroupCount> count(List<CurrentEmployee> employees, List<String> keys,
                                          Function<CurrentEmployee, String> classifier) {
        Map<String, Long> counts = employees.stream()
                .collect(Collectors.groupingBy(classifier, Collectors.counting()));
        return keys.stream().map(key -> new GroupCount(key, counts.getOrDefault(key, 0L))).toList();
    }

    private static List<String> keys(Enum<?>[] values) {
        return Stream.of(values).map(Enum::name).toList();
    }

    private static List<String> keysWithUnknown(Enum<?>[] values) {
        return Stream.concat(keys(values).stream(), Stream.of(UNKNOWN)).toList();
    }

    private static String nameOrUnknown(Enum<?> value) {
        return value == null ? UNKNOWN : value.name();
    }
}
