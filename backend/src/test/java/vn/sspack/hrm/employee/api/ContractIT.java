package vn.sspack.hrm.employee.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import vn.sspack.hrm.employee.application.ContractStatsService;
import vn.sspack.hrm.employee.application.ContractStatsService.ContractTypeCounts;
import vn.sspack.hrm.employee.application.EmployeeScopeService.EmployeeScope;
import vn.sspack.hrm.support.IntegrationTest;
import vn.sspack.hrm.support.MutableClock;
import vn.sspack.hrm.support.TestUsers;

/**
 * EMP-02 qua HTTP thật trên PostgreSQL 16: vòng đời hợp đồng, chồng thời gian, quyền xem lương, sắp hết hạn,
 * thống kê theo loại, audit không lộ lương, dữ liệu demo.
 */
@IntegrationTest
class ContractIT {

    static final LocalDate HIRE = LocalDate.of(2024, 1, 2);

    @Autowired
    MockMvc mvc;
    @Autowired
    TestUsers testUsers;
    @Autowired
    MutableClock clock;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    JdbcTemplate jdbcTemplate;
    @Autowired
    ContractStatsService stats;

    String hrToken;
    String prefix;
    long companyId;
    LocalDate today;

    @BeforeEach
    void setUp() throws Exception {
        clock.setInstant(Instant.now());
        today = LocalDate.now(clock);
        hrToken = login(testUsers.create("HR").email());
        prefix = "C" + UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase();
        companyId = jdbc.sql("SELECT id FROM hrm.companies WHERE code = 'SSPACK'").query(Long.class).single();
    }

    // ================================================================= vòng đời

    @Test
    @DisplayName("Lập nháp, sửa, kích hoạt, chấm dứt; mỗi bước ghi audit và không lộ số lương")
    void lifecycle() throws Exception {
        long employee = employee("01", department("D"));
        String created = authed(json(post(contractsOf(employee)), body("a-01", "FIXED_TERM", HIRE,
                today.plusDays(100), "18450000", null)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.contractNo").value(prefix + "-A-01"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.baseSalary").value(18450000))
                .andExpect(jsonPath("$.daysLeft").value(Matchers.nullValue()))
                .andExpect(jsonPath("$.editable").value(true))
                .andExpect(jsonPath("$.terminable").value(false))
                .andReturn().getResponse().getContentAsString();
        long id = idOf(created);

        authed(json(put("/api/v1/contracts/" + id), body("a-01", "FIXED_TERM", HIRE, today.plusDays(50), "19000000",
                0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.baseSalary").value(19000000))
                .andExpect(jsonPath("$.version").value(1));
        authed(json(put("/api/v1/contracts/" + id), body("a-01", "FIXED_TERM", HIRE, today.plusDays(50), "1", 0)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));

        activate(id, 1).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.daysLeft").value(50))
                .andExpect(jsonPath("$.editable").value(false))
                .andExpect(jsonPath("$.terminable").value(true));
        authed(json(put("/api/v1/contracts/" + id), body("a-01", "FIXED_TERM", HIRE, today.plusDays(50), "1", 2)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONTRACT_NOT_DRAFT"));

        terminate(id, today.plusDays(1), 2).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CONTRACT_TERMINATION_DATE_INVALID"));
        terminate(id, today, 2).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("TERMINATED"))
                .andExpect(jsonPath("$.terminatedOn").value(today.toString()))
                .andExpect(jsonPath("$.terminable").value(false));

        List<String> audits = jdbc.sql("""
                        SELECT action || ' ' || coalesce(new_value ->> 'status', '') || ' '
                               || coalesce(new_value ->> 'salaryChanged', '-')
                        FROM hrm.audit_logs WHERE entity_type = 'contracts' AND entity_id = :id ORDER BY id
                        """).param("id", id).query(String.class).list();
        assertThat(audits).containsExactly("CREATE DRAFT -", "UPDATE DRAFT true", "UPDATE ACTIVE -",
                "UPDATE TERMINATED -");
        Long leaked = jdbc.sql("""
                        SELECT count(*) FROM hrm.audit_logs WHERE entity_type = 'contracts' AND entity_id = :id
                          AND (coalesce(old_value::text, '') || new_value::text) ~ '18450000|19000000'
                        """).param("id", id).query(Long.class).single();
        assertThat(leaked).isZero();
    }

    @Test
    @DisplayName("Kiểm dữ liệu: thiếu trường 400, số hợp đồng trùng 409 (không phân biệt hoa thường), quy tắc ngày 400")
    void validation() throws Exception {
        long employee = employee("01", department("D"));
        draft(employee, "N1", "INDEFINITE", HIRE, null);

        authed(json(post(contractsOf(employee)), "{\"insuranceSalary\": -1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.contractNo").exists())
                .andExpect(jsonPath("$.errors.type").exists())
                .andExpect(jsonPath("$.errors.startDate").exists())
                .andExpect(jsonPath("$.errors.baseSalary").exists())
                .andExpect(jsonPath("$.errors.insuranceSalary").exists());
        authed(json(post(contractsOf(employee)), body("n1", "INDEFINITE", HIRE, null, "1000", null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONTRACT_NO_EXISTS"));
        authed(json(post(contractsOf(employee)), body("n2", "INDEFINITE", HIRE.minusDays(1), null, "1000", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CONTRACT_START_BEFORE_HIRE"));
        long second = draft(employee, "N3", "INDEFINITE", HIRE, null);
        authed(json(put("/api/v1/contracts/" + second), body("N1", "INDEFINITE", HIRE, null, "1000", 0)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONTRACT_NO_EXISTS"));
    }

    @Test
    @DisplayName("Hai hợp đồng ACTIVE không chồng ngày; nối tiếp thì được; CSDL chặn cả khi ghi thẳng")
    void noOverlap() throws Exception {
        long employee = employee("01", department("D"));
        LocalDate end = HIRE.plusYears(1);
        activate(draft(employee, "A", "FIXED_TERM", HIRE, end), 0).andExpect(status().isOk());
        long touching = draft(employee, "B", "INDEFINITE", end, null);
        activate(touching, 0).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONTRACT_OVERLAP"));
        assertThat(jdbc.sql("SELECT status FROM hrm.contracts WHERE id = :id").param("id", touching)
                .query(String.class).single()).isEqualTo("DRAFT");

        activate(draft(employee, "C", "INDEFINITE", end.plusDays(1), null), 0).andExpect(status().isOk());

        assertThatThrownBy(() -> jdbc.sql("UPDATE hrm.contracts SET status = 'ACTIVE' WHERE id = :id")
                .param("id", touching).update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ex_contracts_no_overlap");
    }

    @Test
    @DisplayName("Hết hạn suy ra theo ngày: qua ngày kết thúc là EXPIRED ngay, không cần job")
    void expiryIsDerived() throws Exception {
        long employee = employee("01", department("D"));
        long id = draft(employee, "A", "FIXED_TERM", HIRE, today);
        activate(id, 0).andExpect(jsonPath("$.status").value("ACTIVE")).andExpect(jsonPath("$.daysLeft").value(0));

        clock.advance(Duration.ofDays(1));
        hrToken = login(testUsers.create("HR").email());
        authed(get(contractsOf(employee))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("EXPIRED"))
                .andExpect(jsonPath("$[0].terminable").value(false));
        terminate(id, today, 1).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONTRACT_NOT_ACTIVE"));
    }

    @Test
    @DisplayName("Nhân viên đã nghỉ việc: không lập, sửa, kích hoạt; vẫn chấm dứt được hợp đồng còn lại")
    void leftEmployee() throws Exception {
        long employee = employee("01", department("D"));
        long active = draft(employee, "A", "FIXED_TERM", HIRE, today.plusDays(5));
        activate(active, 0).andExpect(status().isOk());
        long draft = draft(employee, "B", "INDEFINITE", today.plusDays(6), null);
        jdbc.sql("UPDATE hrm.employees SET status = 'RESIGNED' WHERE id = :id").param("id", employee).update();

        authed(json(post(contractsOf(employee)), body("X", "INDEFINITE", HIRE, null, "1000", null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONTRACT_EMPLOYEE_LEFT"));
        activate(draft, 0).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONTRACT_EMPLOYEE_LEFT"));
        terminate(active, today, 1).andExpect(status().isOk());
    }

    // ================================================================= quyền và phạm vi

    @Test
    @DisplayName("Xem: HR thấy hết; chính chủ thấy trừ nháp; quản lý 403 với cấp dưới; ngoài phạm vi 404")
    void whoCanRead() throws Exception {
        long department = department("D");
        long manager = employee("01", department);
        long staff = employee("02", department);
        long stranger = employee("03", department("O"));
        TestUsers.Created managerUser = testUsers.create("MANAGER", "EMPLOYEE");
        TestUsers.Created staffUser = testUsers.create("EMPLOYEE");
        link(manager, managerUser.id());
        link(staff, staffUser.id());
        setHead(department, manager);
        activate(draft(staff, "A", "FIXED_TERM", HIRE, today.plusDays(9)), 0).andExpect(status().isOk());
        draft(staff, "B", "INDEFINITE", today.plusDays(10), null);
        String managerToken = login(managerUser.email());
        String staffToken = login(staffUser.email());

        authed(get(contractsOf(staff))).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].status", Matchers.contains("DRAFT", "ACTIVE")));
        as(staffToken, get(contractsOf(staff))).andExpect(status().isOk())
                .andExpect(jsonPath("$", Matchers.hasSize(1)))
                .andExpect(jsonPath("$[0].baseSalary").value(1000))
                .andExpect(jsonPath("$[0].terminable").value(false));
        as(staffToken, get(contractsOf(manager))).andExpect(status().isNotFound());
        as(managerToken, get("/api/v1/employees/" + staff)).andExpect(status().isOk());
        as(managerToken, get(contractsOf(staff))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CONTRACT_ACCESS_DENIED"));
        as(managerToken, get(contractsOf(stranger))).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("EMPLOYEE_NOT_FOUND"));
        as(managerToken, get(contractsOf(manager))).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Ghi và xem sắp hết hạn cần employee:manage: 403 trước khi kiểm dữ liệu")
    void writeNeedsManage() throws Exception {
        long employee = employee("01", department("D"));
        long contract = draft(employee, "A", "INDEFINITE", HIRE, null);
        TestUsers.Created user = testUsers.create("MANAGER", "EMPLOYEE");
        link(employee, user.id());
        String token = login(user.email());

        for (MockHttpServletRequestBuilder request : List.of(
                json(post(contractsOf(employee)), "{}"),
                json(put("/api/v1/contracts/" + contract), "{}"),
                json(post("/api/v1/contracts/" + contract + "/activate"), "{}"),
                json(post("/api/v1/contracts/" + contract + "/terminate"), "{}"),
                get("/api/v1/contracts/expiring"))) {
            as(token, request).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }
    }

    @Test
    @DisplayName("Có employee:manage nhưng phạm vi hẹp: nhân viên ngoài phạm vi 404 ở mọi thao tác ghi")
    void manageWithinScope() throws Exception {
        long mine = department("D");
        long head = employee("01", mine);
        long inside = employee("02", mine);
        long outside = employee("03", department("O"));
        long outsideContract = draft(outside, "O", "FIXED_TERM", HIRE, today.plusDays(3));
        activate(outsideContract, 0).andExpect(status().isOk());
        activate(draft(inside, "I", "FIXED_TERM", HIRE, today.plusDays(3)), 0).andExpect(status().isOk());
        TestUsers.Created user = testUsers.create(scopedHrRole());
        link(head, user.id());
        setHead(mine, head);
        String token = login(user.email());

        as(token, get(contractsOf(inside))).andExpect(status().isOk());
        as(token, get(contractsOf(outside))).andExpect(status().isNotFound());
        as(token, json(post(contractsOf(outside)), body("Z", "INDEFINITE", HIRE, null, "1000", null)))
                .andExpect(status().isNotFound());
        as(token, json(put("/api/v1/contracts/" + outsideContract), body("Z", "INDEFINITE", HIRE, null, "1", 1)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONTRACT_NOT_FOUND"));
        as(token, json(post("/api/v1/contracts/" + outsideContract + "/terminate"),
                "{\"terminatedOn\": \"%s\", \"version\": 1}".formatted(today))).andExpect(status().isNotFound());
        as(token, get("/api/v1/contracts/expiring")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].employeeId", Matchers.contains((int) inside)));
    }

    // ================================================================= sắp hết hạn, thống kê

    @Test
    @DisplayName("Sắp hết hạn: ACTIVE kết thúc trong [hôm nay, hôm nay + days], gần nhất trước, không có lương")
    void expiring() throws Exception {
        long department = department("D");
        long inThirty = expiringEmployee("01", department, 30);
        long endsToday = expiringEmployee("02", department, 0);
        expiringEmployee("03", department, 31);
        long expired = employee("04", department);
        activate(draft(expired, "04", "FIXED_TERM", HIRE, today.minusDays(1)), 0).andExpect(status().isOk());
        draft(employee("05", department), "05", "FIXED_TERM", HIRE, today.plusDays(5));
        long ended = employee("06", department);
        long endedContract = draft(ended, "06", "FIXED_TERM", HIRE, today.plusDays(5));
        activate(endedContract, 0).andExpect(status().isOk());
        terminate(endedContract, today, 1).andExpect(status().isOk());

        String page = authed(get("/api/v1/contracts/expiring?days=30&size=500")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        List<Integer> mine = JsonPath.read(page, "$.content[?(@.employeeCode =~ /" + prefix + ".*/)].employeeId");
        assertThat(mine).containsExactly((int) endsToday, (int) inThirty);
        List<Object> first = JsonPath.read(page, "$.content[?(@.employeeId == " + inThirty + ")].daysLeft");
        assertThat(first).containsExactly(30);
        assertThat(page).contains("Phòng " + prefix + "D").doesNotContain("alary");

        authed(get("/api/v1/contracts/expiring?days=0&size=1")).andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.content[0].daysLeft").value(0));
        for (int bad : new int[] {-1, 366}) {
            authed(get("/api/v1/contracts/expiring?days=" + bad)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("CONTRACT_DAYS_INVALID"));
        }
    }

    @Test
    @DisplayName("Thống kê theo loại hợp đồng hiện hành, lọc theo phạm vi, có nhóm chưa có hợp đồng")
    void statsByType() throws Exception {
        long department = department("D");
        long other = department("O");
        String[][] rows = {{"01", "PROBATION"}, {"02", "FIXED_TERM"}, {"03", "FIXED_TERM"}, {"04", "INDEFINITE"}};
        for (String[] row : rows) {
            long e = employee(row[0], department);
            activate(draft(e, row[0], row[1], HIRE, "INDEFINITE".equals(row[1]) ? null : today), 0)
                    .andExpect(status().isOk());
        }
        employee("05", department);
        draft(employee("06", department), "06", "INDEFINITE", HIRE, null);
        long future = employee("07", department);
        activate(draft(future, "07", "INDEFINITE", today.plusDays(1), null), 0).andExpect(status().isOk());
        long left = employee("08", department);
        jdbc.sql("UPDATE hrm.employees SET status = 'RESIGNED' WHERE id = :id").param("id", left).update();
        long self = employee("09", other);

        ContractTypeCounts counts = stats.countByCurrentType(companyId,
                new EmployeeScope(false, Set.of(department), null));
        assertThat(counts).isEqualTo(new ContractTypeCounts(1, 2, 1, 3));
        assertThat(counts.total()).isEqualTo(7);
        assertThat(stats.countByCurrentType(companyId, new EmployeeScope(false, Set.of(), self)))
                .isEqualTo(new ContractTypeCounts(0, 0, 0, 1));
        assertThat(stats.countByCurrentType(companyId, new EmployeeScope(false, Set.of(), null)).total()).isZero();
        assertThat(stats.countByCurrentType(companyId, new EmployeeScope(true, Set.of(), null)).total())
                .isGreaterThanOrEqualTo(8);
    }

    // ================================================================= dữ liệu demo

    @Test
    @Transactional
    @DisplayName("Seed demo: đủ 25 nhân viên, 3 hợp đồng sắp hết hạn, chạy lại không đổi gì (rollback sau test)")
    void demoSeed() throws Exception {
        jdbcTemplate.execute("SET LOCAL search_path TO hrm, public");
        for (String file : List.of("departments", "job_grades_positions", "users", "workforce",
                "workforce_contracts", "workforce_contracts")) {
            jdbcTemplate.execute(new ClassPathResource("db/dev/R__demo_" + file + ".sql")
                    .getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
        }

        String demo = " FROM contracts c JOIN employees e ON e.id = c.employee_id WHERE e.employee_code ~ '^SP00[0-2][0-9]$'";
        assertThat(jdbc.sql("SELECT count(DISTINCT e.id)" + demo).query(Long.class).single()).isEqualTo(25);
        assertThat(jdbc.sql("SELECT count(*)" + demo).query(Long.class).single()).isEqualTo(40);
        assertThat(jdbc.sql("SELECT count(*)" + demo + " AND c.start_date < e.hire_date").query(Long.class).single())
                .isZero();
        assertThat(jdbc.sql("SELECT e.employee_code" + demo + " AND c.status = 'ACTIVE' "
                + "AND c.end_date BETWEEN current_date AND current_date + 30 ORDER BY 1").query(String.class).list())
                .containsExactly("SP0008", "SP0013", "SP0015");
    }

    // ================================================================= tiện ích

    private static String contractsOf(long employeeId) {
        return "/api/v1/employees/" + employeeId + "/contracts";
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private String body(String no, String type, LocalDate start, LocalDate end, String salary, Integer version) {
        return """
                {"contractNo": "%s-%s", "type": "%s", "startDate": "%s", "endDate": %s, "baseSalary": %s,
                 "version": %s}
                """.formatted(prefix, no, type, start, end == null ? "null" : "\"" + end + "\"", salary, version);
    }

    private long draft(long employeeId, String no, String type, LocalDate start, LocalDate end) throws Exception {
        return idOf(authed(json(post(contractsOf(employeeId)), body(no, type, start, end, "1000", null)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    private ResultActions activate(long id, int version) throws Exception {
        return authed(json(post("/api/v1/contracts/" + id + "/activate"), "{\"version\": " + version + "}"));
    }

    private ResultActions terminate(long id, LocalDate on, int version) throws Exception {
        return authed(json(post("/api/v1/contracts/" + id + "/terminate"),
                "{\"terminatedOn\": \"%s\", \"version\": %d}".formatted(on, version)));
    }

    private long expiringEmployee(String suffix, long departmentId, int days) throws Exception {
        long employee = employee(suffix, departmentId);
        activate(draft(employee, suffix, "FIXED_TERM", HIRE, today.plusDays(days)), 0).andExpect(status().isOk());
        return employee;
    }

    private static long idOf(String body) {
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private long department(String suffix) throws Exception {
        return idOf(authed(json(post("/api/v1/departments"), """
                {"code": "%1$s", "name": "Phòng %1$s", "parentId": null}
                """.formatted(prefix + suffix)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    private long employee(String suffix, long departmentId) {
        return jdbc.sql("""
                        INSERT INTO hrm.employees (company_id, employee_code, full_name, department_id, hire_date, status)
                        VALUES (:company, :code, 'Nhân viên thử', :department, :hire, 'ACTIVE') RETURNING id
                        """)
                .param("company", companyId).param("code", prefix + "-" + suffix).param("department", departmentId)
                .param("hire", HIRE).query(Long.class).single();
    }

    /** Vai trò tự tạo: có employee:manage nhưng chỉ trong cây phòng ban mình làm trưởng. */
    private String scopedHrRole() {
        String code = prefix + "_HR";
        jdbc.sql("""
                        WITH r AS (
                            INSERT INTO hrm.roles (company_id, code, name, data_scope)
                            VALUES (:company, :code, :code, 'DEPARTMENT_TREE') RETURNING id)
                        INSERT INTO hrm.role_permissions (role_id, permission_id)
                        SELECT r.id, p.id FROM r, hrm.permissions p
                        WHERE p.code IN ('employee:read', 'employee:manage')
                        """).param("company", companyId).param("code", code).update();
        return code;
    }

    private void link(long employeeId, long userId) {
        jdbc.sql("UPDATE hrm.employees SET user_id = :u WHERE id = :id").param("u", userId).param("id", employeeId)
                .update();
    }

    private void setHead(long departmentId, long employeeId) {
        jdbc.sql("UPDATE hrm.departments SET head_employee_id = :e WHERE id = :id").param("e", employeeId)
                .param("id", departmentId).update();
    }

    private ResultActions authed(MockHttpServletRequestBuilder request) throws Exception {
        return as(hrToken, request);
    }

    private ResultActions as(String token, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private String login(String email) throws Exception {
        String body = mvc.perform(json(post("/api/v1/auth/login"), """
                        {"email": "%s", "password": "%s"}
                        """.formatted(email, TestUsers.PASSWORD)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }
}
