package vn.sspack.hrm.employee.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.jayway.jsonpath.JsonPath;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import vn.sspack.hrm.support.IntegrationTest;
import vn.sspack.hrm.support.MutableClock;
import vn.sspack.hrm.support.TestUsers;

/**
 * EMP-03 qua HTTP thật trên PostgreSQL 16: ghi sự kiện và cập nhật hồ sơ, ghi bù không đè giá trị mới, lịch sử
 * chỉ thêm dòng, quyền xem dòng lương, audit, backfill và dữ liệu demo.
 */
@IntegrationTest
class EmploymentHistoryIT {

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

    String hrToken;
    String prefix;
    long companyId;
    LocalDate today;
    long departmentA;
    long departmentB;
    long positionA;
    long positionB;

    @BeforeEach
    void setUp() throws Exception {
        clock.setInstant(Instant.now());
        today = LocalDate.now(clock);
        hrToken = login(testUsers.create("HR").email());
        prefix = "H" + UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase();
        companyId = jdbc.sql("SELECT id FROM hrm.companies WHERE code = 'SSPACK'").query(Long.class).single();
        departmentA = department("A");
        departmentB = department("B");
        long grade = idOf(authed(json(post("/api/v1/job-grades"), """
                {"code": "%sG", "name": "Cấp thử", "minSalary": 6000000, "maxSalary": 9000000}
                """.formatted(prefix))).andExpect(status().isCreated()));
        positionA = position("PA", grade);
        positionB = position("PB", grade);
    }

    // ================================================================= ghi và cập nhật hồ sơ

    @Test
    @DisplayName("Tạo hồ sơ sinh dòng HIRE; điều chuyển, bổ nhiệm đổi hồ sơ trong cùng lần ghi; mới nhất trước; có audit")
    void recordUpdatesProfile() throws Exception {
        long employee = create("01", departmentA);
        authed(json(post(historyOf(employee)), event("TRANSFER", HIRE.plusDays(10), departmentB, null, 0)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.profileUpdated").value(true))
                .andExpect(jsonPath("$.entry.departmentName").value("Phòng " + prefix + "B"))
                .andExpect(jsonPath("$.entry.decisionNo").value("QĐ-1"));
        profile(employee).andExpect(jsonPath("$.departmentId").value(departmentB))
                .andExpect(jsonPath("$.positionId").value(positionA))
                .andExpect(jsonPath("$.version").value(1));
        authed(json(post(historyOf(employee)), event("PROMOTION", today, departmentA, positionB, 1)))
                .andExpect(status().isCreated());
        profile(employee).andExpect(jsonPath("$.departmentId").value(departmentA))
                .andExpect(jsonPath("$.positionId").value(positionB));

        authed(get(historyOf(employee))).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].type", Matchers.contains("PROMOTION", "TRANSFER", "HIRE")))
                .andExpect(jsonPath("$[0].positionName").value("Chức danh " + prefix + "PB"))
                .andExpect(jsonPath("$[1].positionId").value(Matchers.nullValue()))
                .andExpect(jsonPath("$[2].effectiveDate").value(HIRE.toString()))
                .andExpect(jsonPath("$[2].departmentId").value(departmentA))
                .andExpect(jsonPath("$[2].positionId").value(positionA));
        assertThat(jdbc.sql("""
                        SELECT new_value ->> 'eventType' FROM hrm.audit_logs
                        WHERE entity_type = 'employment_histories' AND (new_value ->> 'employeeId')::bigint = :id
                        ORDER BY id
                        """).param("id", employee).query(String.class).list())
                .containsExactly("HIRE", "TRANSFER", "PROMOTION");
        assertThat(jdbc.sql("""
                        SELECT (old_value ->> 'departmentId') || '>' || (new_value ->> 'departmentId')
                        FROM hrm.audit_logs
                        WHERE entity_type = 'employees' AND entity_id = :id AND action = 'UPDATE' ORDER BY id
                        """).param("id", employee).query(String.class).list())
                .containsExactly(departmentA + ">" + departmentB, departmentB + ">" + departmentA);
    }

    @Test
    @DisplayName("Ghi bù sự kiện cũ: không đè giá trị do sự kiện muộn hơn đặt; xét riêng phòng ban và chức danh")
    void backdatedDoesNotOverwrite() throws Exception {
        long employee = create("01", departmentA);
        authed(json(post(historyOf(employee)), event("TRANSFER", HIRE.plusDays(100), departmentB, null, 0)))
                .andExpect(status().isCreated());
        long closed = department("C");
        jdbc.sql("UPDATE hrm.departments SET is_active = false WHERE id = :id").param("id", closed).update();

        // Phòng ban đã ngừng hoạt động vẫn ghi bù được vì không gán vào hồ sơ; chức danh chưa có gì muộn hơn nên đổi
        authed(json(post(historyOf(employee)), event("PROMOTION", HIRE.plusDays(50), closed, positionB, 1)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.profileUpdated").value(true));
        profile(employee).andExpect(jsonPath("$.departmentId").value(departmentB))
                .andExpect(jsonPath("$.positionId").value(positionB));
        authed(json(post(historyOf(employee)), event("PROMOTION", HIRE.plusDays(20), null, positionA, 2)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.profileUpdated").value(false));
        profile(employee).andExpect(jsonPath("$.positionId").value(positionB))
                .andExpect(jsonPath("$.version").value(2));
        authed(get(historyOf(employee))).andExpect(jsonPath("$[1].departmentName").value("Phòng " + prefix + "C"));

        // Cùng ngày: dòng ghi sau là dòng đính chính, được áp dụng
        authed(json(post(historyOf(employee)), event("TRANSFER", HIRE.plusDays(100), departmentA, null, 2)))
                .andExpect(jsonPath("$.profileUpdated").value(true));
        profile(employee).andExpect(jsonPath("$.departmentId").value(departmentA));
        authed(json(post(historyOf(employee)), event("TRANSFER", today, closed, null, 3)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMPLOYEE_DEPARTMENT_INACTIVE"));
    }

    @Test
    @DisplayName("Sửa thẳng phòng ban, chức danh trong hồ sơ sinh một dòng hiệu lực hôm nay; sửa thông tin khác thì không")
    void profileEditIsRecorded() throws Exception {
        long employee = create("01", departmentA);
        authed(json(put("/api/v1/employees/" + employee), employeeJson("01", "Tên mới", departmentA, positionA, 0)))
                .andExpect(status().isOk());
        authed(get(historyOf(employee))).andExpect(jsonPath("$", Matchers.hasSize(1)));

        authed(json(put("/api/v1/employees/" + employee), employeeJson("01", "Tên mới", departmentB, positionA, 1)))
                .andExpect(status().isOk());
        authed(json(put("/api/v1/employees/" + employee), employeeJson("01", "Tên mới", departmentA, positionB, 2)))
                .andExpect(status().isOk());
        authed(get(historyOf(employee)))
                .andExpect(jsonPath("$[*].type", Matchers.contains("PROMOTION", "TRANSFER", "HIRE")))
                .andExpect(jsonPath("$[0].effectiveDate").value(today.toString()))
                .andExpect(jsonPath("$[0].departmentId").value(departmentA))
                .andExpect(jsonPath("$[0].positionId").value(positionB))
                .andExpect(jsonPath("$[1].departmentId").value(departmentB))
                .andExpect(jsonPath("$[1].note").value("Cập nhật trực tiếp trong hồ sơ"));
    }

    @Test
    @DisplayName("Kiểm dữ liệu: thiếu trường, ngày ngoài khoảng, loại không cho phép, phiên bản cũ, không tìm thấy")
    void validation() throws Exception {
        long employee = create("01", departmentA);
        authed(json(post(historyOf(employee)), "{\"decisionNo\": \"" + "x".repeat(51) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.type").exists())
                .andExpect(jsonPath("$.errors.effectiveDate").exists())
                .andExpect(jsonPath("$.errors.version").exists())
                .andExpect(jsonPath("$.errors.decisionNo").exists());
        String[][] bad = {
                {event("TRANSFER", today.plusDays(1), departmentB, null, 0), "400",
                        "EMPLOYMENT_HISTORY_DATE_IN_FUTURE"},
                {event("TRANSFER", HIRE.minusDays(1), departmentB, null, 0), "400",
                        "EMPLOYMENT_HISTORY_BEFORE_HIRE"},
                {event("HIRE", today, departmentB, null, 0), "400", "EMPLOYMENT_HISTORY_TYPE_NOT_ALLOWED"},
                {event("TRANSFER", today, 0L, null, 0), "400", "EMPLOYEE_DEPARTMENT_NOT_FOUND"},
                {event("PROMOTION", today, null, 0L, 0), "400", "EMPLOYEE_POSITION_NOT_FOUND"},
                {event("TRANSFER", today, departmentB, null, 9), "409", "CONCURRENT_MODIFICATION"}};
        for (String[] row : bad) {
            authed(json(post(historyOf(employee)), row[0])).andExpect(status().is(Integer.parseInt(row[1])))
                    .andExpect(jsonPath("$.code").value(row[2]));
        }
        authed(get(historyOf(employee))).andExpect(jsonPath("$", Matchers.hasSize(1)));
        authed(get(historyOf(0))).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Hai người ghi cùng lúc trên cùng phiên bản: một người được, một người 409, không có dòng thừa")
    void concurrentRecording() throws Exception {
        long employee = create("01", departmentA);
        Callable<Integer> call = () -> authed(json(post(historyOf(employee)),
                event("TRANSFER", today, departmentB, null, 0))).andReturn().getResponse().getStatus();
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Future<Integer>> results = pool.invokeAll(List.of(call, call));
            assertThat(List.of(results.get(0).get(), results.get(1).get())).containsExactlyInAnyOrder(201, 409);
        }
        authed(get(historyOf(employee))).andExpect(jsonPath("$", Matchers.hasSize(2)));
    }

    // ================================================================= chỉ thêm dòng

    @Test
    @DisplayName("CSDL chặn sửa, xóa, TRUNCATE; chặn dòng sai trường theo loại")
    void appendOnly() throws Exception {
        long employee = create("01", departmentA);
        for (String sql : List.of(
                "UPDATE hrm.employment_histories SET note = 'x' WHERE employee_id = " + employee,
                "DELETE FROM hrm.employment_histories WHERE employee_id = " + employee,
                "TRUNCATE hrm.employment_histories")) {
            assertThatThrownBy(() -> jdbcTemplate.execute(sql)).as(sql).rootCause()
                    .hasMessageContaining("chỉ cho phép thêm dòng");
        }
        assertThatThrownBy(() -> jdbcTemplate.execute("""
                INSERT INTO hrm.employment_histories (employee_id, event_type, effective_date, department_id)
                VALUES (%d, 'SALARY_CHANGE', current_date, %d)
                """.formatted(employee, departmentA))).hasMessageContaining("employment_histories_event_fields");
    }

    // ================================================================= quyền, phạm vi, dòng lương

    @Test
    @DisplayName("Dòng lương: HR và chính chủ thấy; quản lý thấy các dòng khác; ngoài phạm vi 404; ghi chú không vào audit")
    void salaryRowVisibility() throws Exception {
        long manager = create("01", departmentA);
        long staff = create("02", departmentA);
        long stranger = create("03", departmentB);
        authed(json(post(historyOf(staff)), event("SALARY_CHANGE", today, null, null, 0)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.profileUpdated").value(false));
        authed(json(post(historyOf(manager)), event("SALARY_CHANGE", today, null, null, 0)))
                .andExpect(status().isCreated());
        TestUsers.Created managerUser = testUsers.create("MANAGER", "EMPLOYEE");
        TestUsers.Created staffUser = testUsers.create("EMPLOYEE");
        link(manager, managerUser.id());
        link(staff, staffUser.id());
        setHead(departmentA, manager);
        String managerToken = login(managerUser.email());
        String staffToken = login(staffUser.email());

        authed(get(historyOf(staff))).andExpect(jsonPath("$[*].type", Matchers.contains("SALARY_CHANGE", "HIRE")));
        as(staffToken, get(historyOf(staff))).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].type", Matchers.contains("SALARY_CHANGE", "HIRE")));
        as(managerToken, get(historyOf(staff))).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].type", Matchers.contains("HIRE")));
        as(managerToken, get(historyOf(manager)))
                .andExpect(jsonPath("$[*].type", Matchers.contains("SALARY_CHANGE", "HIRE")));
        as(managerToken, get(historyOf(stranger))).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("EMPLOYEE_NOT_FOUND"));
        as(staffToken, get(historyOf(manager))).andExpect(status().isNotFound());
        as(managerToken, json(post(historyOf(staff)), "{}")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        String audited = jdbc.sql("""
                        SELECT new_value::text FROM hrm.audit_logs WHERE entity_type = 'employment_histories'
                          AND new_value ->> 'eventType' = 'SALARY_CHANGE' AND (new_value ->> 'employeeId')::bigint = :id
                        """).param("id", staff).query(String.class).single();
        assertThat(audited).contains("QĐ-1").doesNotContain("Ghi chú thử");
    }

    @Test
    @DisplayName("employee:manage phạm vi hẹp: nhân viên ngoài phạm vi 404, chuyển sang phòng ban ngoài phạm vi 403")
    void manageWithinScope() throws Exception {
        long head = create("01", departmentA);
        long inside = create("02", departmentA);
        long outside = create("03", departmentB);
        TestUsers.Created user = testUsers.create(scopedHrRole());
        link(head, user.id());
        setHead(departmentA, head);
        String token = login(user.email());

        as(token, json(post(historyOf(outside)), event("TRANSFER", today, departmentA, null, 0)))
                .andExpect(status().isNotFound());
        as(token, json(post(historyOf(inside)), event("TRANSFER", today, departmentB, null, 0)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("EMPLOYEE_OUT_OF_SCOPE"));
        as(token, json(post(historyOf(inside)), event("PROMOTION", today, null, positionB, 0)))
                .andExpect(status().isCreated());
    }

    // ================================================================= migration, dữ liệu demo

    @Test
    @Transactional
    @DisplayName("V14 backfill: thêm HIRE cho người chưa có, để trống phòng ban và chức danh, không thêm lần hai")
    void backfill() throws Exception {
        long withHire = create("01", departmentA);
        long without = jdbc.sql("""
                        INSERT INTO hrm.employees (company_id, employee_code, full_name, department_id, hire_date, status)
                        VALUES (:company, :code, 'Nhân viên cũ', :department, :hire, 'ACTIVE') RETURNING id
                        """).param("company", companyId).param("code", prefix + "-OLD")
                .param("department", departmentA).param("hire", HIRE).query(Long.class).single();
        Matcher insert = Pattern.compile("INSERT INTO hrm\\.employment_histories.*?'HIRE'\\);", Pattern.DOTALL)
                .matcher(sql("db/migration/V14__employment_history.sql"));
        assertThat(insert.find()).isTrue();
        jdbcTemplate.execute(insert.group());
        jdbcTemplate.execute(insert.group());

        String rows = """
                SELECT effective_date || ' ' || coalesce(department_id::text, '-') || ' ' || coalesce(position_id::text, '-')
                FROM hrm.employment_histories WHERE event_type = 'HIRE' AND employee_id = :id
                """;
        assertThat(jdbc.sql(rows).param("id", without).query(String.class).list()).containsExactly(HIRE + " - -");
        assertThat(jdbc.sql(rows).param("id", withHire).query(String.class).list())
                .containsExactly(HIRE + " " + departmentA + " " + positionA);
    }

    @Test
    @Transactional
    @DisplayName("Seed demo: 25 dòng vào làm, 8 sự kiện, khớp hồ sơ hiện tại, chạy lại không đổi (rollback sau test)")
    void demoSeed() throws Exception {
        jdbcTemplate.execute("SET LOCAL search_path TO hrm, public");
        for (String file : List.of("departments", "job_grades_positions", "users", "workforce", "workforce_history",
                "workforce_history")) {
            jdbcTemplate.execute(sql("db/dev/R__demo_" + file + ".sql"));
        }
        String demo = " FROM employment_histories h JOIN employees e ON e.id = h.employee_id "
                + "WHERE e.employee_code ~ '^SP00[0-2][0-9]$'";
        assertThat(count(demo + " AND h.event_type = 'HIRE' AND h.department_id IS NOT NULL")).isEqualTo(25);
        assertThat(count(demo + " AND h.event_type <> 'HIRE'")).isEqualTo(8);
        assertThat(count(demo + " AND h.effective_date NOT BETWEEN e.hire_date AND current_date "
                + "AND h.event_type <> 'HIRE'")).isZero();
        for (String column : List.of("department_id", "position_id")) {
            assertThat(count(" FROM employees e WHERE e.employee_code ~ '^SP00[0-2][0-9]$' AND e." + column
                    + " IS DISTINCT FROM (SELECT h." + column + " FROM employment_histories h WHERE h.employee_id = e.id"
                    + " AND h." + column + " IS NOT NULL ORDER BY h.effective_date DESC, h.id DESC LIMIT 1)"))
                    .as(column).isZero();
        }
    }

    // ================================================================= tiện ích

    private long count(String fromWhere) {
        return jdbc.sql("SELECT count(*)" + fromWhere).query(Long.class).single();
    }

    private static String sql(String path) throws Exception {
        return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
    }

    private static String historyOf(long employeeId) {
        return "/api/v1/employees/" + employeeId + "/employment-histories";
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static String event(String type, LocalDate date, Long department, Long position, int version) {
        return """
                {"type": "%s", "effectiveDate": "%s", "departmentId": %s, "positionId": %s, "decisionNo": "QĐ-1",
                 "note": "Ghi chú thử", "version": %d}
                """.formatted(type, date, department, position, version);
    }

    private long create(String suffix, long departmentId) throws Exception {
        return idOf(authed(json(post("/api/v1/employees"),
                employeeJson(suffix, "Nhân viên thử", departmentId, positionA, null)))
                .andExpect(status().isCreated()));
    }

    private String employeeJson(String suffix, String name, long departmentId, long positionId, Integer version) {
        return """
                {"code": "%s-%s", "fullName": "%s", "departmentId": %d, "positionId": %d, "hireDate": "%s",
                 "status": "ACTIVE", "version": %s}
                """.formatted(prefix, suffix, name, departmentId, positionId, HIRE, version);
    }

    private ResultActions profile(long employeeId) throws Exception {
        return authed(get("/api/v1/employees/" + employeeId)).andExpect(status().isOk());
    }

    private static long idOf(ResultActions result) throws Exception {
        return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id")).longValue();
    }

    private long department(String suffix) throws Exception {
        return idOf(authed(json(post("/api/v1/departments"), """
                {"code": "%1$s", "name": "Phòng %1$s", "parentId": null}
                """.formatted(prefix + suffix))).andExpect(status().isCreated()));
    }

    private long position(String suffix, long grade) throws Exception {
        return idOf(authed(json(post("/api/v1/positions"), """
                {"code": "%1$s", "name": "Chức danh %1$s", "jobGradeId": %2$d}
                """.formatted(prefix + suffix, grade))).andExpect(status().isCreated()));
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
