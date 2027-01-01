package vn.sspack.hrm.leave.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import vn.sspack.hrm.leave.application.HolidayService;
import vn.sspack.hrm.leave.application.LeaveBalanceService;
import vn.sspack.hrm.leave.application.LeaveBalanceService.BalanceView;
import vn.sspack.hrm.leave.domain.DayPart;
import vn.sspack.hrm.leave.domain.LeaveDay;
import vn.sspack.hrm.leave.domain.LeaveDayCalculator;
import vn.sspack.hrm.shared.api.RequestActor;
import vn.sspack.hrm.shared.error.ApiException;
import vn.sspack.hrm.support.IntegrationTest;
import vn.sspack.hrm.support.MutableClock;
import vn.sspack.hrm.support.TestUsers;

/**
 * LEV-01, LEV-06 và quỹ phép trên PostgreSQL 16 thật: quyền, loại nghỉ, ngày lễ, phạm vi dữ liệu của quỹ,
 * giữ/trả/trừ theo đơn, chốt năm chạy lại an toàn, hai đơn cùng lúc, audit.
 */
@IntegrationTest
class LeaveConfigurationIT {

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
    LeaveBalanceService balances;

    @Autowired
    HolidayService holidays;

    TestUsers.Created hr;
    String hrToken;
    long companyId;
    String prefix;
    RequestActor actor;

    @BeforeEach
    void setUp() throws Exception {
        clock.setInstant(Instant.now());
        hr = testUsers.create("HR");
        hrToken = login(hr.email());
        companyId = jdbc.sql("SELECT id FROM hrm.companies WHERE code = 'SSPACK'").query(Long.class).single();
        actor = new RequestActor(companyId, hr.id(), "127.0.0.1");
        prefix = "T" + UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase();
    }

    // ================================================================= quyền

    @Test
    @DisplayName("Nhân viên đọc được loại nghỉ và ngày lễ, mọi thao tác cấu hình trả 403 trước khi kiểm dữ liệu")
    void permissions() throws Exception {
        String employee = login(testUsers.create("EMPLOYEE").email());
        as(employee, get("/api/v1/leave-types")).andExpect(status().isOk());
        as(employee, get("/api/v1/holidays")).andExpect(status().isOk());

        for (MockHttpServletRequestBuilder request : List.of(
                json(post("/api/v1/leave-types"), "{}"),
                json(put("/api/v1/leave-types/1"), "{}"),
                json(put("/api/v1/leave-types/1/status"), "{}"),
                json(post("/api/v1/holidays"), "{}"),
                json(post("/api/v1/holidays/copy"), "{}"),
                json(put("/api/v1/holidays/1"), "{}"),
                delete("/api/v1/holidays/1"),
                json(post("/api/v1/leave-balances/close"), "{}"))) {
            as(employee, request).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }

        String interviewer = login(testUsers.create("INTERVIEWER").email());
        for (String url : List.of("/api/v1/leave-types", "/api/v1/holidays", "/api/v1/leave-balances",
                "/api/v1/leave-balances/me")) {
            as(interviewer, get(url)).andExpect(status().isForbidden());
        }
        // HR không có vai trò Nhân viên thì không có quỹ của mình
        as(hrToken, get("/api/v1/leave-balances/me")).andExpect(status().isForbidden());
    }

    // ================================================================= loại nghỉ

    @Test
    @DisplayName("5 loại mặc định có cờ trừ quỹ và có lương đúng như cấu hình")
    void seededTypes() {
        List<String> seeded = jdbc.sql("""
                        SELECT code || ':' || deduct_balance || ':' || is_paid FROM hrm.leave_types
                        WHERE code IN ('ANNUAL', 'SICK', 'PERSONAL_PAID', 'UNPAID', 'MATERNITY') ORDER BY id
                        """).query(String.class).list();

        assertThat(seeded).containsExactlyInAnyOrder("ANNUAL:true:true", "SICK:false:false",
                "PERSONAL_PAID:false:true", "UNPAID:false:false", "MATERNITY:false:false");
    }

    @Test
    @DisplayName("Loại nghỉ: tạo, sửa, tắt; loại tắt chỉ người cấu hình thấy; audit đủ ba dòng")
    void typeLifecycle() throws Exception {
        long id = createType(prefix.toLowerCase() + "_a");

        as(hrToken, json(post("/api/v1/leave-types"), typeJson(prefix + "_A")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LEAVE_TYPE_CODE_EXISTS"));
        as(hrToken, json(post("/api/v1/leave-types"), "{\"code\": \"A B\", \"name\": \"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.code").exists())
                .andExpect(jsonPath("$.errors.name").exists())
                .andExpect(jsonPath("$.errors.paid").exists());

        // Mã gửi kèm khi sửa bị bỏ qua
        String update = """
                {"code": "KHAC", "name": "Tên mới", "deductBalance": true, "paid": false,
                 "maxDaysPerRequest": 2.5, "version": 0}
                """;
        as(hrToken, json(put("/api/v1/leave-types/" + id), update))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(prefix + "_A"))
                .andExpect(jsonPath("$.name").value("Tên mới"))
                .andExpect(jsonPath("$.maxDaysPerRequest").value(2.5))
                .andExpect(jsonPath("$.version").value(1));
        as(hrToken, json(put("/api/v1/leave-types/" + id), update))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        as(hrToken, json(put("/api/v1/leave-types/" + id + "/status"), "{\"active\": false, \"version\": 1}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
        as(hrToken, json(put("/api/v1/leave-types/" + id + "/status"), "{\"active\": false, \"version\": 2}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(2));
        as(hrToken, json(put("/api/v1/leave-types/999999999/status"), "{\"active\": false, \"version\": 0}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("LEAVE_TYPE_NOT_FOUND"));

        String employee = login(testUsers.create("EMPLOYEE").email());
        String mine = "$[?(@.id == " + id + ")]";
        as(employee, get("/api/v1/leave-types").param("includeInactive", "true"))
                .andExpect(jsonPath(mine).isEmpty());
        as(hrToken, get("/api/v1/leave-types")).andExpect(jsonPath(mine).isEmpty());
        as(hrToken, get("/api/v1/leave-types").param("includeInactive", "true"))
                .andExpect(jsonPath(mine).isNotEmpty());

        assertThat(auditActions("leave_types", id)).containsExactly("CREATE", "UPDATE", "UPDATE");
    }

    @Test
    @DisplayName("Loại đã có đơn nghỉ: đổi cờ bị chặn, đổi tên vẫn được")
    void usedType() throws Exception {
        long type = createType(prefix + "_U");
        insertRequest(createEmployee("01", LocalDate.of(2020, 1, 1), null, null), type, LocalDate.of(2032, 5, 3));

        as(hrToken, json(put("/api/v1/leave-types/" + type), """
                {"name": "X", "deductBalance": true, "paid": true, "version": 0}
                """)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LEAVE_TYPE_IN_USE"));
        as(hrToken, json(put("/api/v1/leave-types/" + type), """
                {"name": "Đổi tên", "deductBalance": false, "paid": true, "version": 0}
                """)).andExpect(status().isOk());
    }

    // ================================================================= ngày lễ

    @Test
    @DisplayName("Ngày lễ: thêm, trùng ngày 409, sửa, xóa; sao chép chỉ lấy ngày cố định và chạy lại an toàn")
    void holidayLifecycleAndCopy() throws Exception {
        // Năm 2061–2062 chỉ test này dùng
        long fixed = createHoliday("2061-09-02", "Quốc khánh", true);
        long lunar = createHoliday("2061-01-21", "Mùng 1 Tết", false);
        createHoliday("2062-05-01", "Lao động (đã nhập)", true);
        createHoliday("2061-05-01", "Lao động", true);

        as(hrToken, json(post("/api/v1/holidays"), holidayJson("2061-09-02", "Trùng", false)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("HOLIDAY_DATE_EXISTS"));
        as(hrToken, json(post("/api/v1/holidays"), "{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.date").exists())
                .andExpect(jsonPath("$.errors.name").exists());

        as(hrToken, json(post("/api/v1/holidays/copy"), "{\"year\": 2062}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.copied.length()").value(1))
                .andExpect(jsonPath("$.copied[0].date").value("2062-09-02"))
                .andExpect(jsonPath("$.existing").value(1))
                .andExpect(jsonPath("$.manual[0]").value("Mùng 1 Tết"));
        as(hrToken, json(post("/api/v1/holidays/copy"), "{\"year\": 2062}"))
                .andExpect(jsonPath("$.copied.length()").value(0))
                .andExpect(jsonPath("$.existing").value(2));
        as(hrToken, json(post("/api/v1/holidays/copy"), "{\"year\": 2060}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("HOLIDAY_SOURCE_EMPTY"));

        String moved = """
                {"date": "%s", "name": "Mùng 2 Tết", "fixedSolar": false, "version": 0}
                """;
        as(hrToken, json(put("/api/v1/holidays/" + lunar), moved.formatted("2061-09-02")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("HOLIDAY_DATE_EXISTS"));
        as(hrToken, json(put("/api/v1/holidays/" + lunar), moved.formatted("2061-01-22")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.date").value("2061-01-22"));
        as(hrToken, delete("/api/v1/holidays/" + fixed)).andExpect(status().isNoContent());
        as(hrToken, delete("/api/v1/holidays/" + fixed))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("HOLIDAY_NOT_FOUND"));

        as(hrToken, get("/api/v1/holidays").param("year", "2061"))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].name").value("Mùng 2 Tết"));
        as(hrToken, get("/api/v1/holidays").param("year", "99999"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("LEAVE_YEAR_INVALID"));
        assertThat(holidays.datesBetween(companyId, LocalDate.of(2061, 1, 1), LocalDate.of(2061, 1, 31)))
                .containsExactly(LocalDate.of(2061, 1, 22));
        assertThat(auditActions("holidays", fixed)).containsExactly("CREATE", "DELETE");
        assertThat(auditActions("holidays", lunar)).containsExactly("CREATE", "UPDATE");
    }

    @Test
    @Transactional
    @DisplayName("Dữ liệu demo ngày lễ 2026 chạy được hai lần và không trùng")
    void demoScript() {
        for (int i = 0; i < 2; i++) {
            jdbcTemplate.execute((java.sql.Connection connection) -> {
                connection.createStatement().execute("SET LOCAL search_path TO hrm");
                ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/dev/R__demo_leave.sql"));
                return null;
            });
        }

        assertThat(jdbc.sql("""
                SELECT count(*) FROM hrm.holidays WHERE holiday_date BETWEEN '2026-01-01' AND '2026-12-31'
                """).query(Integer.class).single()).isEqualTo(12);
    }

    // ================================================================= quỹ: xem

    @Test
    @DisplayName("Quỹ của tôi: số tạm tính theo chính sách, không ghi gì; tài khoản không có hồ sơ 404")
    void myBalance() throws Exception {
        TestUsers.Created user = testUsers.create("EMPLOYEE");
        int year = LocalDate.now(clock).getYear();
        long employee = createEmployee("01", LocalDate.of(year - 7, 1, 1), user.id(), null);
        String token = login(user.email());

        as(token, get("/api/v1/leave-balances/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.year").value(year))
                .andExpect(jsonPath("$.opened").value(false))
                .andExpect(jsonPath("$.entitledDays").value(13.0))
                .andExpect(jsonPath("$.availableDays").value(13.0));
        as(token, get("/api/v1/leave-balances/me").param("year", String.valueOf(year - 8)))
                .andExpect(jsonPath("$.entitledDays").value(0.0))
                .andExpect(jsonPath("$.availableAt").value((year - 8) + "-12-31"));
        as(token, get("/api/v1/leave-balances/me").param("year", "1999")).andExpect(status().isBadRequest());
        assertThat(jdbc.sql("SELECT count(*) FROM hrm.leave_balances WHERE employee_id = :id")
                .param("id", employee).query(Integer.class).single()).isZero();

        as(login(testUsers.create("EMPLOYEE").email()), get("/api/v1/leave-balances/me"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("LEAVE_EMPLOYEE_NOT_LINKED"));
    }

    @Test
    @DisplayName("Danh sách quỹ lọc theo phạm vi: nhân viên thấy mình, trưởng đơn vị thấy đơn vị mình, HR thấy hết")
    void listIsScoped() throws Exception {
        TestUsers.Created head = testUsers.create("MANAGER", "EMPLOYEE");
        TestUsers.Created staff = testUsers.create("EMPLOYEE");
        long department = createDepartment("D1");
        long headId = createEmployee("01", LocalDate.of(2020, 1, 1), head.id(), department);
        createEmployee("02", LocalDate.of(2020, 1, 1), staff.id(), department);
        createEmployee("03", LocalDate.of(2020, 1, 1), null, createDepartment("D2"));
        jdbc.sql("UPDATE hrm.departments SET head_employee_id = :e WHERE id = :d")
                .param("e", headId).param("d", department).update();

        assertThat(listedCodes(login(staff.email()))).containsExactly(prefix + "-02");
        assertThat(listedCodes(login(head.email()))).containsExactly(prefix + "-01", prefix + "-02");
        assertThat(listedCodes(hrToken)).contains(prefix + "-01", prefix + "-02", prefix + "-03");

        as(hrToken, get("/api/v1/leave-balances").param("size", "2").param("page", "0"))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].departmentName").exists())
                .andExpect(jsonPath("$.content[0].balance.entitledDays").exists());
    }

    // ================================================================= quỹ: giữ, trả, trừ

    @Test
    @DisplayName("Đơn vắt qua hai năm: giữ rồi trừ vào quỹ từng năm, lịch sử và audit đầy đủ")
    void holdAndDeductAcrossYears() {
        setToday("2031-12-01");
        long employee = createEmployee("01", LocalDate.of(2030, 3, 1), null, null);
        // 30/12/2031 là thứ Ba, 02/01/2032 là thứ Sáu
        LocalDate start = LocalDate.of(2031, 12, 30);
        List<LeaveDay> days = LeaveDayCalculator.workingDays(start, DayPart.AFTERNOON, LocalDate.of(2032, 1, 2),
                DayPart.FULL, Set.of(LocalDate.of(2032, 1, 1)));
        long request = insertRequest(employee, annualType(), start);

        balances.hold(actor, employee, request, days);

        assertThat(balance(employee, 2031).pendingDays()).isEqualByComparingTo("1.5");
        assertThat(balance(employee, 2032).pendingDays()).isEqualByComparingTo("1");
        assertThat(balance(employee, 2031).availableDays()).isEqualByComparingTo("10.5");
        assertCode("LEAVE_BALANCE_ALREADY_HELD", () -> balances.hold(actor, employee, request, days));

        balances.deduct(actor, request);

        assertThat(balance(employee, 2031).pendingDays()).isEqualByComparingTo("0");
        assertThat(balance(employee, 2031).usedDays()).isEqualByComparingTo("1.5");
        assertThat(balance(employee, 2032).usedDays()).isEqualByComparingTo("1");
        assertCode("LEAVE_BALANCE_NOT_HELD", () -> balances.release(actor, request));
        assertThat(transactionsOf(employee, 2031)).containsExactly("ACCRUE:12.0", "HOLD:1.5", "DEDUCT:1.5");
        assertThat(auditActions("leave_balances", balanceId(employee, 2031)))
                .containsExactly("CREATE", "UPDATE", "UPDATE");
    }

    @Test
    @DisplayName("Trả phép khi từ chối; thiếu phép thì báo số thiếu và không giữ gì")
    void releaseAndInsufficient() {
        setToday("2031-02-03");
        long employee = createEmployee("01", LocalDate.of(2030, 3, 1), null, null);
        LocalDate start = LocalDate.of(2031, 6, 2);
        List<LeaveDay> tenDays = LeaveDayCalculator.workingDays(start, DayPart.FULL, LocalDate.of(2031, 6, 13),
                DayPart.FULL, Set.of());
        List<LeaveDay> fifteenDays = LeaveDayCalculator.workingDays(start, DayPart.FULL, LocalDate.of(2031, 6, 20),
                DayPart.FULL, Set.of());
        long request = insertRequest(employee, annualType(), start);

        assertThat(balances.shortage(companyId, employee, fifteenDays)).isEqualByComparingTo("3");
        assertCode("LEAVE_BALANCE_INSUFFICIENT", () -> balances.hold(actor, employee, request, fifteenDays));
        assertThat(balances.shortage(companyId, employee, tenDays)).isEqualByComparingTo("0");

        balances.hold(actor, employee, request, tenDays);
        balances.release(actor, request);

        assertThat(balance(employee, 2031).availableDays()).isEqualByComparingTo("12");
        assertThat(transactionsOf(employee, 2031)).containsExactly("ACCRUE:12.0", "HOLD:10.0", "RELEASE:10.0");
        assertCode("EMPLOYEE_NOT_FOUND", () -> balances.hold(actor, 999_999_999L, request, tenDays));
    }

    @Test
    @DisplayName("Hai đơn gửi cùng lúc không tiêu cùng một phép: đúng một đơn được giữ")
    void concurrentHolds() throws Exception {
        setToday("2031-02-03");
        long employee = createEmployee("01", LocalDate.of(2030, 3, 1), null, null);
        List<Callable<String>> tasks = new ArrayList<>();
        for (LocalDate start : List.of(LocalDate.of(2031, 6, 2), LocalDate.of(2031, 8, 4))) {
            long request = insertRequest(employee, annualType(), start);
            List<LeaveDay> tenDays = LeaveDayCalculator.workingDays(start, DayPart.FULL, start.plusDays(11),
                    DayPart.FULL, Set.of());
            tasks.add(() -> {
                try {
                    balances.hold(actor, employee, request, tenDays);
                    return "OK";
                } catch (ApiException e) {
                    return e.code();
                }
            });
        }

        List<String> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            for (Future<String> future : pool.invokeAll(tasks)) {
                results.add(future.get());
            }
        }

        assertThat(results).containsExactlyInAnyOrder("OK", "LEAVE_BALANCE_INSUFFICIENT");
        assertThat(balance(employee, 2031).pendingDays()).isEqualByComparingTo("10");
    }

    // ================================================================= quỹ: chốt năm

    @Test
    @DisplayName("Chốt năm: chuyển phép dư có hạn 31/03, chạy lại không cộng hai lần, chỉ thêm phần mới phát sinh")
    void closeYear() {
        setToday("2041-06-02");
        long employee = createEmployee("01", LocalDate.of(2040, 3, 1), null, null);
        long newcomer = createEmployee("02", LocalDate.of(2042, 1, 20), null, null);
        balances.getOrCreate(actor, employee, 2041);
        LocalDate start = LocalDate.of(2041, 12, 2);
        long request = insertRequest(employee, annualType(), start);
        balances.hold(actor, employee, request, LeaveDayCalculator.workingDays(start, DayPart.FULL,
                start.plusDays(1), DayPart.FULL, Set.of()));
        setToday("2042-02-03");

        balances.closeYear(actor, 2042);

        BalanceView current = balance(employee, 2042);
        assertThat(current.carriedDays()).isEqualByComparingTo("10");
        assertThat(current.carryExpireOn()).isEqualTo("2042-03-31");
        assertThat(current.availableDays()).isEqualByComparingTo("22");
        assertThat(balance(employee, 2041).availableDays()).isEqualByComparingTo("0");
        assertThat(balance(newcomer, 2042).entitledDays()).isEqualByComparingTo("11");

        LeaveBalanceService.CloseResult again = balances.closeYear(actor, 2042);

        assertThat(again.opened()).isZero();
        assertThat(again.carriedEmployees()).isZero();
        assertThat(balance(employee, 2042).carriedDays()).isEqualByComparingTo("10");

        // Đơn năm cũ bị từ chối sau khi chốt: chạy lại chuyển nốt 2 ngày
        balances.release(actor, request);
        assertThat(balances.closeYear(actor, 2042).carriedDays()).isEqualByComparingTo("2");
        assertThat(balance(employee, 2042).carriedDays()).isEqualByComparingTo("12");
        assertThat(transactionsOf(employee, 2042))
                .containsExactly("ACCRUE:12.0", "CARRY_OVER:10.0", "CARRY_OVER:2.0");

        setToday("2042-04-01");
        assertThat(balance(employee, 2042).availableDays()).isEqualByComparingTo("12");
    }

    @Test
    @DisplayName("Chốt qua API: năm hiện tại 200, năm khác 409, thiếu năm 400")
    void closeYearApi() throws Exception {
        int year = LocalDate.now(clock).getYear();
        createEmployee("01", LocalDate.of(2020, 1, 1), null, null);

        as(hrToken, json(post("/api/v1/leave-balances/close"), "{\"year\": " + year + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.year").value(year))
                .andExpect(jsonPath("$.withoutPrevious").isNumber());
        as(hrToken, json(post("/api/v1/leave-balances/close"), "{\"year\": " + (year + 1) + "}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LEAVE_CLOSE_YEAR_INVALID"));
        as(hrToken, json(post("/api/v1/leave-balances/close"), "{}")).andExpect(status().isBadRequest());
    }

    // ================================================================= tiện ích

    private void setToday(String date) {
        clock.setInstant(Instant.parse(date + "T02:00:00Z"));
    }

    private BalanceView balance(long employeeId, int year) {
        return balances.getOrCreate(actor, employeeId, year);
    }

    private static void assertCode(String code, org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.code()).isEqualTo(code));
    }

    private long annualType() {
        return jdbc.sql("SELECT id FROM hrm.leave_types WHERE code = 'ANNUAL' AND company_id = :c")
                .param("c", companyId).query(Long.class).single();
    }

    private long balanceId(long employeeId, int year) {
        return jdbc.sql("SELECT id FROM hrm.leave_balances WHERE employee_id = :e AND year = :y")
                .param("e", employeeId).param("y", year).query(Long.class).single();
    }

    private List<String> transactionsOf(long employeeId, int year) {
        return jdbc.sql("""
                        SELECT txn_type || ':' || days FROM hrm.leave_balance_transactions
                        WHERE leave_balance_id = :b ORDER BY id
                        """).param("b", balanceId(employeeId, year)).query(String.class).list();
    }

    private List<String> auditActions(String table, long id) {
        return jdbc.sql("""
                        SELECT action FROM hrm.audit_logs
                        WHERE entity_type = :table AND entity_id = :id AND user_id = :userId ORDER BY id
                        """)
                .param("table", table).param("id", id).param("userId", hr.id()).query(String.class).list();
    }

    private List<String> listedCodes(String token) throws Exception {
        List<String> codes = new ArrayList<>();
        int pages = 1;
        for (int page = 0; page < pages; page++) {
            String body = as(token, get("/api/v1/leave-balances").param("size", "100")
                    .param("page", String.valueOf(page)))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            codes.addAll(JsonPath.read(body, "$.content[*].employeeCode"));
            pages = JsonPath.read(body, "$.totalPages");
        }
        return codes;
    }

    private long createDepartment(String suffix) {
        long id = jdbc.sql("""
                        INSERT INTO hrm.departments (company_id, code, name, path)
                        VALUES (:c, :code, 'Phòng thử', '/tmp/') RETURNING id
                        """).param("c", companyId).param("code", prefix + "-" + suffix).query(Long.class).single();
        jdbc.sql("UPDATE hrm.departments SET path = '/' || id || '/' WHERE id = :id").param("id", id).update();
        return id;
    }

    private long createEmployee(String suffix, LocalDate hireDate, Long userId, Long departmentId) {
        long department = departmentId == null ? createDepartment("D" + suffix) : departmentId;
        return jdbc.sql("""
                        INSERT INTO hrm.employees
                            (company_id, employee_code, full_name, department_id, hire_date, status, user_id)
                        VALUES (:c, :code, 'Nhân viên thử', :d, :hire, 'ACTIVE', :u) RETURNING id
                        """)
                .param("c", companyId).param("code", prefix + "-" + suffix).param("d", department)
                .param("hire", hireDate).param("u", userId, java.sql.Types.BIGINT).query(Long.class).single();
    }

    private long insertRequest(long employeeId, long typeId, LocalDate date) {
        return jdbc.sql("""
                        INSERT INTO hrm.leave_requests
                            (company_id, employee_id, leave_type_id, start_date, end_date, total_days)
                        VALUES (:c, :e, :t, :d, :d, :days) RETURNING id
                        """)
                .param("c", companyId).param("e", employeeId).param("t", typeId).param("d", date)
                .param("days", BigDecimal.ONE).query(Long.class).single();
    }

    private static String typeJson(String code) {
        return """
                {"code": "%s", "name": "Loại %s", "deductBalance": false, "paid": true}
                """.formatted(code, code);
    }

    private long createType(String code) throws Exception {
        return id(as(hrToken, json(post("/api/v1/leave-types"), typeJson(code))).andExpect(status().isCreated()));
    }

    private static String holidayJson(String date, String name, boolean fixed) {
        return """
                {"date": "%s", "name": "%s", "fixedSolar": %s}
                """.formatted(date, name, fixed);
    }

    private long createHoliday(String date, String name, boolean fixed) throws Exception {
        return id(as(hrToken, json(post("/api/v1/holidays"), holidayJson(date, name, fixed)))
                .andExpect(status().isCreated()));
    }

    private static long id(ResultActions result) throws Exception {
        return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id")).longValue();
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private ResultActions as(String token, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private String login(String email) throws Exception {
        String body = mvc.perform(json(post("/api/v1/auth/login"), """
                        {"email": "%s", "password": "%s"}
                        """.formatted(email, TestUsers.PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }
}
