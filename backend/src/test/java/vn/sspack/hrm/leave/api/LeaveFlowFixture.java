package vn.sspack.hrm.leave.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import vn.sspack.hrm.support.MutableClock;
import vn.sspack.hrm.support.TestUsers;

/**
 * Một đơn vị thử có trưởng, nhân viên và một HR; "hôm nay" là thứ Hai 03/03/2036 để không đụng ngày lễ và quỹ của
 * lớp test khác. Mỗi test có nhân viên riêng với 12 ngày phép.
 */
abstract class LeaveFlowFixture {

    static final String URL = "/api/v1/leave-requests";
    static final LocalDate TODAY = LocalDate.of(2036, 3, 3);

    @Autowired
    MockMvc mvc;
    @Autowired
    TestUsers testUsers;
    @Autowired
    MutableClock clock;
    @Autowired
    JdbcClient jdbc;

    long companyId;
    String prefix;
    TestUsers.Created staff;
    TestUsers.Created head;
    TestUsers.Created hr;
    String staffToken;
    String headToken;
    String hrToken;
    long staffId;
    long headId;
    long department;

    @BeforeEach
    void setUpUnit() throws Exception {
        clock.setInstant(Instant.now());
        companyId = jdbc.sql("SELECT id FROM hrm.companies WHERE code = 'SSPACK'").query(Long.class).single();
        prefix = "L" + UUID.randomUUID().toString().replace("-", "").substring(0, 7).toUpperCase();
        staff = testUsers.create("EMPLOYEE");
        head = testUsers.create("MANAGER", "EMPLOYEE");
        hr = testUsers.create("HR");
        staffToken = login(staff.email());
        headToken = login(head.email());
        hrToken = login(hr.email());
        department = department("D1");
        staffId = employee("01", "Nhân viên " + prefix, staff.id(), department);
        headId = employee("02", "Trưởng " + prefix, head.id(), department);
        jdbc.sql("UPDATE hrm.departments SET head_employee_id = :e WHERE id = :d")
                .param("e", headId).param("d", department).update();
        clock.setInstant(Instant.parse(TODAY + "T02:00:00Z"));
    }

    // ================================================================= đơn nghỉ

    /** Gửi đơn cả ngày, trả về mã đơn. */
    long submit(String token, String type, LocalDate start, LocalDate end) throws Exception {
        return idOf(as(token, json(post(URL), request(type, start, "FULL", end, "FULL")))
                .andExpect(status().isCreated()));
    }

    String request(String type, LocalDate start, String startHalf, LocalDate end, String endHalf) {
        return """
                {"leaveTypeId": %d, "startDate": "%s", "startHalf": "%s", "endDate": "%s", "endHalf": "%s",
                 "reason": "Chuyện riêng bí mật"}
                """.formatted(typeId(type), start, startHalf, end, endHalf);
    }

    long typeId(String code) {
        return jdbc.sql("SELECT id FROM hrm.leave_types WHERE code = :code AND company_id = :c")
                .param("code", code).param("c", companyId).query(Long.class).single();
    }

    String statusOf(long requestId) {
        return jdbc.sql("SELECT status FROM hrm.leave_requests WHERE id = :id").param("id", requestId)
                .query(String.class).single();
    }

    /** "đã dùng/đang giữ" của quỹ năm 2036. */
    String balanceOf(long employeeId) {
        return jdbc.sql("""
                        SELECT trim_scale(used_days) || '/' || trim_scale(pending_days) FROM hrm.leave_balances
                        WHERE employee_id = :e AND year = 2036
                        """).param("e", employeeId).query(String.class).optional().orElse("chưa có quỹ");
    }

    List<String> balanceTransactions(long requestId) {
        return jdbc.sql("""
                        SELECT txn_type || ':' || trim_scale(days) FROM hrm.leave_balance_transactions
                        WHERE leave_request_id = :id ORDER BY id
                        """).param("id", requestId).query(String.class).list();
    }

    List<String> notificationsOf(TestUsers.Created user) {
        return jdbc.sql("SELECT type || ' ' || link FROM hrm.notifications WHERE user_id = :u ORDER BY id")
                .param("u", user.id()).query(String.class).list();
    }

    // ================================================================= dữ liệu

    long department(String suffix) {
        long id = jdbc.sql("""
                        INSERT INTO hrm.departments (company_id, code, name, path)
                        VALUES (:c, :code, 'Phòng thử', '/tmp/') RETURNING id
                        """).param("c", companyId).param("code", prefix + "-" + suffix).query(Long.class).single();
        jdbc.sql("UPDATE hrm.departments SET path = '/' || id || '/' WHERE id = :id").param("id", id).update();
        return id;
    }

    long employee(String suffix, String name, Long userId, long departmentId) {
        return jdbc.sql("""
                        INSERT INTO hrm.employees
                            (company_id, employee_code, full_name, department_id, hire_date, status, user_id)
                        VALUES (:c, :code, :name, :d, DATE '2034-01-02', 'ACTIVE', :u) RETURNING id
                        """)
                .param("c", companyId).param("code", prefix + "-" + suffix).param("name", name)
                .param("d", departmentId).param("u", userId, java.sql.Types.BIGINT).query(Long.class).single();
    }

    long leaveType(String suffix, boolean active, BigDecimal maxDays) {
        return jdbc.sql("""
                        INSERT INTO hrm.leave_types
                            (company_id, code, name, deduct_balance, is_paid, is_active, max_days_per_request)
                        VALUES (:c, :code, 'Loại thử', FALSE, TRUE, :active, :max) RETURNING id
                        """).param("c", companyId).param("code", prefix + "_" + suffix).param("active", active)
                .param("max", maxDays, java.sql.Types.NUMERIC).query(Long.class).single();
    }

    // ================================================================= HTTP

    static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    ResultActions as(String token, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    static long idOf(ResultActions result) throws Exception {
        return ((Number) JsonPath.read(body(result), "$.id")).longValue();
    }

    static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }

    String login(String email) throws Exception {
        return JsonPath.read(body(mvc.perform(json(post("/api/v1/auth/login"), """
                {"email": "%s", "password": "%s"}
                """.formatted(email, TestUsers.PASSWORD))).andExpect(status().isOk())), "$.accessToken");
    }

    /** "200" hoặc "409 MÃ_LỖI". */
    static String outcome(ResultActions result) throws Exception {
        int status = result.andReturn().getResponse().getStatus();
        return status < 400 ? String.valueOf(status) : status + " " + JsonPath.read(body(result), "$.code");
    }

    /** Chạy các lượt gọi cùng một lúc và trả kết quả theo thứ tự. */
    static List<String> race(List<Callable<ResultActions>> calls) throws Exception {
        CyclicBarrier start = new CyclicBarrier(calls.size());
        try (ExecutorService pool = Executors.newFixedThreadPool(calls.size())) {
            List<Future<String>> futures = calls.stream().map(call -> pool.submit(() -> {
                start.await();
                return outcome(call.call());
            })).toList();
            List<String> outcomes = new java.util.ArrayList<>();
            for (Future<String> future : futures) {
                outcomes.add(future.get());
            }
            assertThat(outcomes).hasSize(calls.size());
            return outcomes;
        }
    }
}
