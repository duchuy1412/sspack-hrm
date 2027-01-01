package vn.sspack.hrm.dashboard.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import vn.sspack.hrm.employee.application.ContractStatsService;
import vn.sspack.hrm.employee.application.EmployeeScopeService.EmployeeScope;
import vn.sspack.hrm.support.IntegrationTest;
import vn.sspack.hrm.support.MutableClock;
import vn.sspack.hrm.support.TestUsers;

/**
 * DSH-01, DSH-02 qua HTTP thật trên PostgreSQL 16. Số chính xác được kiểm qua tài khoản quản lý chỉ thấy nhánh
 * riêng của test, vì CSDL dùng chung với các lớp test khác.
 */
@IntegrationTest
class WorkforceDashboardIT {

    static final String TREND = "/api/v1/dashboard/workforce-trend";
    static final String STRUCTURE = "/api/v1/dashboard/workforce-structure";

    @Autowired
    MockMvc mvc;
    @Autowired
    TestUsers testUsers;
    @Autowired
    MutableClock clock;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    ContractStatsService contractStats;

    String prefix;
    long companyId;
    long parent;
    long child;
    String managerToken;
    int sequence;

    /** Hôm nay là 15/07/2027. Quản lý làm trưởng nhánh {@code parent}, vào làm từ 2020. */
    @BeforeEach
    void setUp() throws Exception {
        clock.setInstant(Instant.parse("2027-07-15T03:00:00Z"));
        prefix = "W" + UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase();
        companyId = jdbc.sql("SELECT id FROM hrm.companies WHERE code = 'SSPACK'").query(Long.class).single();
        parent = department("P", null);
        child = department("C", parent);
        long manager = employee(parent, "2020-01-01", "ACTIVE", null, "MALE", "1980-05-05");
        TestUsers.Created user = testUsers.create("MANAGER", "EMPLOYEE");
        jdbc.sql("UPDATE hrm.employees SET user_id = :u WHERE id = :id").param("u", user.id()).param("id", manager)
                .update();
        jdbc.sql("UPDATE hrm.departments SET head_employee_id = :e WHERE id = :id").param("e", manager)
                .param("id", parent).update();
        managerToken = login(user.email());
    }

    @AfterEach
    void resetClock() {
        clock.setInstant(Instant.now());
    }

    @Test
    @DisplayName("Xu hướng: vào, nghỉ, tỷ lệ từng tháng; tháng hiện tại chốt hôm nay; chỉ nhánh của quản lý")
    void trend() throws Exception {
        employee(child, "2027-05-31", "ACTIVE", null, null, null);
        employee(child, "2021-01-01", "RESIGNED", "2027-05-31", null, null);
        employee(child, "2021-01-01", "TERMINATED", "2027-06-01", null, null);
        employee(child, "2027-06-10", "RESIGNED", "2027-06-20", null, null);
        employee(child, "2027-07-15", "PROBATION", null, null, null);
        employee(child, "2027-07-16", "PROBATION", null, null, null);
        employee(department("X", null), "2021-01-01", "RESIGNED", "2027-06-01", null, null);

        String body = as(managerToken, TREND + "?months=4").andExpect(status().isOk())
                .andExpect(jsonPath("$.unresolvedLeavers").value(0))
                .andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<List<String>>read(body, "$.months[*].month"))
                .containsExactly("2027-04", "2027-05", "2027-06", "2027-07");
        assertThat(JsonPath.<List<String>>read(body, "$.months[*].asOf"))
                .containsExactly("2027-04-30", "2027-05-31", "2027-06-30", "2027-07-15");
        assertThat(JsonPath.<List<Integer>>read(body, "$.months[*].headcount")).containsExactly(3, 3, 2, 3);
        assertThat(JsonPath.<List<Integer>>read(body, "$.months[*].hires")).containsExactly(0, 1, 1, 1);
        assertThat(JsonPath.<List<Integer>>read(body, "$.months[*].leavers")).containsExactly(0, 1, 2, 0);
        // Tháng 6: 2 / ((3 + 2) / 2) = 80%
        assertThat(JsonPath.<List<Double>>read(body, "$.months[*].turnoverRate"))
                .containsExactly(0.0, 33.3, 80.0, 0.0);
    }

    @Test
    @DisplayName("Mặc định 12 tháng; trước khi có ai thì tỷ lệ là null; hồ sơ nghỉ thiếu ngày được báo, không tính")
    void unresolvedAndNull() throws Exception {
        jdbc.sql("UPDATE hrm.employees SET hire_date = '2027-07-01' WHERE department_id = :d").param("d", parent)
                .update();
        employee(child, "2021-01-01", "RESIGNED", null, null, null);
        employee(child, "2021-01-01", "RESIGNED", "2027-07-16", null, null);

        as(managerToken, TREND).andExpect(status().isOk())
                .andExpect(jsonPath("$.months.length()").value(12))
                .andExpect(jsonPath("$.months[0].month").value("2026-08"))
                .andExpect(jsonPath("$.months[10].headcount").value(0))
                .andExpect(jsonPath("$.months[10].turnoverRate").value((Object) null))
                .andExpect(jsonPath("$.months[11].headcount").value(1))
                .andExpect(jsonPath("$.months[11].turnoverRate").value(0.0))
                .andExpect(jsonPath("$.unresolvedLeavers").value(2));
    }

    @Test
    @DisplayName("Cơ cấu: đếm đúng từng nhóm, có nhóm chưa có thông tin, mỗi cơ cấu cộng bằng tổng và bằng xu hướng")
    void structure() throws Exception {
        long fixed = employee(child, "2026-07-15", "ACTIVE", null, "FEMALE", "2002-07-15");
        contract(fixed, "FIXED_TERM", "2026-07-15", "2027-07-15");
        long indefinite = employee(child, "2017-07-15", "ON_LEAVE", null, "FEMALE", "1972-07-15");
        contract(indefinite, "INDEFINITE", "2018-01-01", null);
        long expired = employee(child, "2027-07-01", "PROBATION", null, "OTHER", "2002-07-16");
        contract(expired, "PROBATION", "2027-07-01", "2027-07-14");
        employee(child, "2023-01-01", "ACTIVE", null, null, null);
        // Không phải nhân viên hiện tại: đã nghỉ, chưa tới ngày vào làm
        employee(child, "2023-01-01", "RESIGNED", "2027-07-15", "MALE", "1990-01-01");
        employee(child, "2027-07-16", "PROBATION", null, "MALE", "1990-01-01");

        String body = as(managerToken, STRUCTURE).andExpect(status().isOk())
                .andExpect(jsonPath("$.asOf").value("2027-07-15"))
                .andExpect(jsonPath("$.total").value(5))
                .andExpect(jsonPath("$.byDepartment[0].departmentId").value((int) child))
                .andExpect(jsonPath("$.byDepartment[0].name").value("Phòng " + prefix + "C"))
                .andExpect(jsonPath("$.byDepartment[0].employees").value(4))
                .andExpect(jsonPath("$.byDepartment[1].employees").value(1))
                .andReturn().getResponse().getContentAsString();

        assertThat(groups(body, "byGender")).containsExactlyInAnyOrderEntriesOf(
                Map.of("MALE", 1, "FEMALE", 2, "OTHER", 1, "UNKNOWN", 1));
        assertThat(groups(body, "byAge")).containsExactlyInAnyOrderEntriesOf(Map.of("UNDER_25", 1,
                "FROM_25_TO_34", 1, "FROM_35_TO_44", 0, "FROM_45_TO_54", 1, "FROM_55", 1, "UNKNOWN", 1));
        assertThat(groups(body, "byTenure")).containsExactlyInAnyOrderEntriesOf(Map.of("UNDER_1_YEAR", 1,
                "FROM_1_TO_3_YEARS", 1, "FROM_3_TO_5_YEARS", 1, "FROM_5_TO_10_YEARS", 1, "FROM_10_YEARS", 1));
        assertThat(groups(body, "byContractType")).containsExactlyInAnyOrderEntriesOf(
                Map.of("PROBATION", 0, "FIXED_TERM", 1, "INDEFINITE", 1, "UNKNOWN", 3));
        assertTotals(body);
        as(managerToken, TREND + "?months=1").andExpect(jsonPath("$.months[0].headcount").value(5));

        // Cùng định nghĩa với ContractStatsService, chỉ khác là bỏ người chưa tới ngày vào làm
        var counts = contractStats.countByCurrentType(companyId,
                new EmployeeScope(false, Set.of(parent, child), null));
        assertThat(counts).isEqualTo(new ContractStatsService.ContractTypeCounts(0, 1, 1, 4));
    }

    @Test
    @DisplayName("HR thấy cả công ty: mọi cơ cấu cộng bằng tổng, tổng bằng số cuối kỳ tháng hiện tại")
    void hrSeesCompany() throws Exception {
        String hr = login(testUsers.create("HR").email());
        String body = as(hr, STRUCTURE).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTotals(body);
        assertThat(JsonPath.<List<Integer>>read(body, "$.byDepartment[*].departmentId")).contains((int) parent);
        int total = JsonPath.read(body, "$.total");
        as(hr, TREND + "?months=1").andExpect(jsonPath("$.months[0].headcount").value(total));
    }

    @Test
    @DisplayName("Tài khoản có quyền nhưng không gắn hồ sơ và phạm vi hẹp: không thấy số liệu nào")
    void emptyScope() throws Exception {
        String token = login(testUsers.create("MANAGER").email());
        as(token, STRUCTURE).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.byDepartment").isEmpty());
        as(token, TREND + "?months=1").andExpect(jsonPath("$.months[0].headcount").value(0));
    }

    @Test
    @DisplayName("403 khi thiếu dashboard:read, 401 khi chưa đăng nhập, 400 khi số tháng ngoài 1–36")
    void accessAndValidation() throws Exception {
        String employee = login(testUsers.create("EMPLOYEE").email());
        for (String url : List.of(TREND + "?months=0", STRUCTURE)) {
            as(employee, url).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
            mvc.perform(get(url)).andExpect(status().isUnauthorized());
        }
        for (int bad : new int[] {0, 37}) {
            as(managerToken, TREND + "?months=" + bad).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("DASHBOARD_MONTHS_INVALID"));
        }
        as(managerToken, TREND + "?months=36").andExpect(status().isOk());
    }

    private static Map<String, Integer> groups(String body, String name) {
        List<Map<String, Object>> rows = JsonPath.read(body, "$." + name);
        return rows.stream().collect(java.util.stream.Collectors.toMap(r -> (String) r.get("key"),
                r -> (Integer) r.get("employees")));
    }

    private static void assertTotals(String body) {
        int total = JsonPath.read(body, "$.total");
        for (String name : List.of("byDepartment", "byGender", "byAge", "byTenure", "byContractType")) {
            List<Integer> counts = JsonPath.read(body, "$." + name + "[*].employees");
            assertThat(counts.stream().mapToInt(Integer::intValue).sum()).as(name).isEqualTo(total);
        }
    }

    private long department(String suffix, Long parentId) {
        long id = jdbc.sql("""
                        INSERT INTO hrm.departments (company_id, parent_id, code, name, path)
                        VALUES (:company, :parent, :code, :name, '/') RETURNING id
                        """)
                .param("company", companyId).param("parent", parentId, java.sql.Types.BIGINT)
                .param("code", prefix + suffix).param("name", "Phòng " + prefix + suffix)
                .query(Long.class).single();
        jdbc.sql("UPDATE hrm.departments SET path = :path WHERE id = :id").param("id", id)
                .param("path", (parentId == null ? "/" : "/" + parentId + "/") + id + "/").update();
        return id;
    }

    private long employee(long departmentId, String hireDate, String status, String terminationDate, String gender,
                          String dateOfBirth) {
        return jdbc.sql("""
                        INSERT INTO hrm.employees (company_id, employee_code, full_name, department_id, hire_date,
                                                   status, termination_date, gender, date_of_birth)
                        VALUES (:company, :code, 'Nhân viên thử', :department, :hire, :status, :left::date, :gender,
                                :dob::date) RETURNING id
                        """)
                .param("company", companyId).param("code", prefix + "-" + ++sequence)
                .param("department", departmentId).param("hire", LocalDate.parse(hireDate)).param("status", status)
                .param("left", terminationDate, java.sql.Types.VARCHAR)
                .param("gender", gender, java.sql.Types.VARCHAR)
                .param("dob", dateOfBirth, java.sql.Types.VARCHAR)
                .query(Long.class).single();
    }

    private void contract(long employeeId, String type, String start, String end) {
        jdbc.sql("""
                        INSERT INTO hrm.contracts (company_id, employee_id, contract_no, contract_type, start_date,
                                                   end_date, base_salary, status)
                        VALUES (:company, :employee, :no, :type, :start::date, :end::date, 1000, 'ACTIVE')
                        """)
                .param("company", companyId).param("employee", employeeId).param("no", prefix + "-" + employeeId)
                .param("type", type).param("start", start).param("end", end, java.sql.Types.VARCHAR).update();
    }

    private ResultActions as(String token, String url) throws Exception {
        return mvc.perform(get(url).header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    /** Access token được kiểm hạn theo giờ thật, nên đăng nhập ở giờ thật rồi trả đồng hồ về ngày của test. */
    private String login(String email) throws Exception {
        Instant testNow = clock.instant();
        clock.setInstant(Instant.now());
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
                        {"email": "%s", "password": "%s"}
                        """.formatted(email, TestUsers.PASSWORD)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        clock.setInstant(testNow);
        return JsonPath.read(body, "$.accessToken");
    }
}
