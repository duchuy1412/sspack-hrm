package vn.sspack.hrm.employee.infrastructure.persistence;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import vn.sspack.hrm.employee.domain.ContractType;
import vn.sspack.hrm.employee.domain.EmploymentSpan;
import vn.sspack.hrm.employee.domain.Gender;

/** Số liệu nhân sự cho dashboard (DSH-01, DSH-02): chỉ lấy cột cần để đếm, không có danh tính hay lương. */
@Repository
public class WorkforceStatsJdbcRepository {

    /** Không hồ sơ hay phòng ban nào có id này; thay cho tập rỗng và null trong câu SQL. */
    private static final long NO_ID = -1;

    private static final String IN_SCOPE = """
            e.company_id = :companyId
              AND (:all OR e.department_id IN (:departmentIds) OR e.id = :selfId)
            """;

    /** Một nhân viên đang làm việc; {@code contractType} null là chưa có hợp đồng hiệu lực. */
    public record CurrentEmployee(long departmentId, Gender gender, LocalDate dateOfBirth, LocalDate hireDate,
                                  ContractType contractType) {
    }

    private final JdbcClient jdbc;

    public WorkforceStatsJdbcRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<EmploymentSpan> spans(long companyId, boolean all, Collection<Long> departmentIds, Long selfId) {
        return scoped("""
                        SELECT e.hire_date, e.status NOT IN %s AS has_left, e.termination_date, count(*) AS employees
                        FROM hrm.employees e
                        WHERE %s
                        GROUP BY 1, 2, 3
                        """.formatted(EmployeeHeadcountJdbcRepository.WORKING_STATUSES, IN_SCOPE),
                companyId, all, departmentIds, selfId)
                .query((rs, n) -> new EmploymentSpan(rs.getObject("hire_date", LocalDate.class),
                        rs.getBoolean("has_left"), rs.getObject("termination_date", LocalDate.class),
                        rs.getLong("employees")))
                .list();
    }

    /**
     * Người đã vào làm và đang ở trạng thái làm việc. Hai hợp đồng ACTIVE không chồng ngày (ràng buộc V12) nên mỗi
     * người có tối đa một dòng.
     */
    public List<CurrentEmployee> currentEmployees(long companyId, LocalDate today, boolean all,
                                                  Collection<Long> departmentIds, Long selfId) {
        return scoped("""
                        SELECT e.department_id, e.gender, e.date_of_birth, e.hire_date, c.contract_type
                        FROM hrm.employees e
                        LEFT JOIN hrm.contracts c ON c.employee_id = e.id AND c.status = 'ACTIVE'
                            AND c.start_date <= :today AND (c.end_date IS NULL OR c.end_date >= :today)
                        WHERE e.status IN %s AND e.hire_date <= :today AND %s
                        """.formatted(EmployeeHeadcountJdbcRepository.WORKING_STATUSES, IN_SCOPE),
                companyId, all, departmentIds, selfId)
                .param("today", today)
                .query((rs, n) -> new CurrentEmployee(rs.getLong("department_id"),
                        enumOrNull(Gender.class, rs.getString("gender")),
                        rs.getObject("date_of_birth", LocalDate.class), rs.getObject("hire_date", LocalDate.class),
                        enumOrNull(ContractType.class, rs.getString("contract_type"))))
                .list();
    }

    private JdbcClient.StatementSpec scoped(String sql, long companyId, boolean all, Collection<Long> departmentIds,
                                            Long selfId) {
        return jdbc.sql(sql)
                .param("companyId", companyId)
                .param("all", all)
                .param("departmentIds", departmentIds.isEmpty() ? List.of(NO_ID) : departmentIds)
                .param("selfId", selfId == null ? NO_ID : selfId);
    }

    private static <E extends Enum<E>> E enumOrNull(Class<E> type, String value) {
        return value == null ? null : Enum.valueOf(type, value);
    }
}
