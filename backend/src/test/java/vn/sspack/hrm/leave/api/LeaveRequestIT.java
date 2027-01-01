package vn.sspack.hrm.leave.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import vn.sspack.hrm.support.IntegrationTest;
import vn.sspack.hrm.support.TestUsers;

/** LEV-02 qua HTTP trên PostgreSQL thật: xem trước, gửi, giữ phép, chồng ngày, phạm vi xem, rút đơn. */
@IntegrationTest
class LeaveRequestIT extends LeaveFlowFixture {

    static final LocalDate FRIDAY = LocalDate.of(2036, 3, 14);

    // ================================================================= quyền

    @Test
    @DisplayName("Thiếu quyền nhận 403 trước khi kiểm dữ liệu")
    void permissions() throws Exception {
        for (MockHttpServletRequestBuilder request : List.of(json(post(URL), "{}"),
                json(post(URL + "/preview"), "{}"), get(URL + "/me"), post(URL + "/1/cancel"))) {
            as(hrToken, request).andExpect(status().isForbidden());
        }
        String interviewer = loginNow(testUsers.create("INTERVIEWER"));
        for (String url : List.of(URL, URL + "/1", URL + "/me")) {
            as(interviewer, get(url)).andExpect(status().isForbidden());
        }
        as(staffToken, json(post(URL), "{}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.leaveTypeId").exists())
                .andExpect(jsonPath("$.errors.startDate").exists())
                .andExpect(jsonPath("$.errors.endHalf").exists());
    }

    // ================================================================= xem trước

    @Test
    @DisplayName("Xem trước: trừ cuối tuần và ngày lễ, nói rõ từng ngày; báo số phép thiếu; không ghi dữ liệu")
    void preview() throws Exception {
        holiday(LocalDate.of(2036, 3, 18));

        // Chiều thứ Sáu 14/03 đến hết thứ Tư 19/03, thứ Ba 18/03 là lễ
        as(staffToken, json(post(URL + "/preview"), request("ANNUAL", FRIDAY, "AFTERNOON", FRIDAY.plusDays(5), "FULL")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalDays").value(2.5))
                .andExpect(jsonPath("$.shortageDays").value(0.0))
                .andExpect(jsonPath("$.deductBalance").value(true))
                .andExpect(jsonPath("$.excludedDays[*].date", contains("2036-03-15", "2036-03-16", "2036-03-18")))
                .andExpect(jsonPath("$.excludedDays[*].reason", contains("WEEKEND", "WEEKEND", "HOLIDAY")));

        // 20 ngày làm việc của tháng 6 so với 12 ngày phép
        String june = request("ANNUAL", LocalDate.of(2036, 6, 2), "FULL", LocalDate.of(2036, 6, 27), "FULL");
        as(staffToken, json(post(URL + "/preview"), june))
                .andExpect(jsonPath("$.totalDays").value(20.0)).andExpect(jsonPath("$.shortageDays").value(8.0));
        as(staffToken, json(post(URL + "/preview"), june.replace("\"leaveTypeId\": " + typeId("ANNUAL"),
                "\"leaveTypeId\": " + typeId("SICK"))))
                .andExpect(jsonPath("$.deductBalance").value(false)).andExpect(jsonPath("$.shortageDays").value(0.0));
        as(staffToken, json(post(URL + "/preview"), request("ANNUAL", FRIDAY.plusDays(1), "FULL",
                FRIDAY.plusDays(2), "FULL")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalDays").value(0.0));

        assertThat(balanceOf(staffId)).isEqualTo("chưa có quỹ");
        assertThat(count("leave_requests", staffId)).isZero();
    }

    // ================================================================= gửi

    @Test
    @DisplayName("Gửi đơn: giữ phép, báo trưởng đơn vị, không lộ lý do trong thông báo và audit")
    void submitHoldsAndNotifies() throws Exception {
        long id = idOf(as(staffToken, json(post(URL), request("ANNUAL", FRIDAY, "AFTERNOON", FRIDAY.plusDays(3), "FULL")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.totalDays").value(1.5))
                .andExpect(jsonPath("$.leaveTypeName").value("Phép năm")));

        assertThat(balanceOf(staffId)).isEqualTo("0/1.5");
        assertThat(notificationsOf(head)).containsExactly("LEAVE_PENDING /approvals");
        assertThat(notificationsOf(staff)).isEmpty();
        assertThat(notificationsOf(hr)).as("cấp 2 chưa tới lượt").isEmpty();
        Map<String, Object> message = jdbc.sql("SELECT title, body FROM hrm.notifications WHERE user_id = :u")
                .param("u", head.id()).query().singleRow();
        assertThat(message.get("title")).isEqualTo("Đơn nghỉ chờ duyệt: Nhân viên " + prefix);
        assertThat(message.get("body")).isEqualTo("Nhân viên " + prefix
                + " xin nghỉ Phép năm từ chiều 14/03/2036 đến 17/03/2036 (1,5 ngày).");
        assertThat(jdbc.sql("""
                SELECT new_value::text FROM hrm.audit_logs WHERE entity_type = 'leave_requests' AND entity_id = :id
                """).param("id", id).query(String.class).list())
                .singleElement().asString().contains("PENDING").doesNotContain("bí mật");
    }

    @Test
    @DisplayName("Vượt quỹ: 409, không để lại đơn, quỹ hay phiếu duyệt; loại không trừ quỹ vẫn gửi được")
    void insufficientBalance() throws Exception {
        LocalDate start = LocalDate.of(2036, 6, 2);
        LocalDate end = LocalDate.of(2036, 6, 18);
        as(staffToken, json(post(URL), request("ANNUAL", start, "FULL", end, "FULL")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LEAVE_BALANCE_INSUFFICIENT"))
                .andExpect(jsonPath("$.shortageDays").value(1.0));
        assertThat(count("leave_requests", staffId)).isZero();
        assertThat(balanceOf(staffId)).isEqualTo("chưa có quỹ");
        assertThat(notificationsOf(head)).isEmpty();

        long sick = submit(staffToken, "SICK", start, end);
        assertThat(balanceTransactions(sick)).isEmpty();
    }

    @Test
    @DisplayName("Chồng ngày tính theo cả ngày: sáng và chiều cùng ngày cũng trùng, khớp ràng buộc CSDL")
    void overlap() throws Exception {
        as(staffToken, json(post(URL), request("ANNUAL", FRIDAY, "MORNING", FRIDAY, "MORNING")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.totalDays").value(0.5));
        String afternoon = request("SICK", FRIDAY, "AFTERNOON", FRIDAY, "AFTERNOON");
        for (String url : List.of(URL, URL + "/preview")) {
            as(staffToken, json(post(url), afternoon)).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("LEAVE_REQUEST_OVERLAP"));
        }
        submit(staffToken, "ANNUAL", FRIDAY.plusDays(3), FRIDAY.plusDays(3));
    }

    @Test
    @DisplayName("Các điều kiện chặn gửi: cuối tuần, quá khứ, dài quá, trước ngày vào làm, loại tắt, vượt tối đa")
    void rejectedInputs() throws Exception {
        assertSubmit("400 LEAVE_NO_WORKING_DAY", "ANNUAL", FRIDAY.plusDays(1), FRIDAY.plusDays(2));
        assertSubmit("400 LEAVE_TOO_FAR_IN_PAST", "SICK", TODAY.minusDays(31), TODAY.minusDays(31));
        assertSubmit("400 LEAVE_RANGE_INVALID", "SICK", FRIDAY, FRIDAY.minusDays(1));
        assertSubmit("400 LEAVE_RANGE_TOO_LONG", "SICK", FRIDAY, FRIDAY.plusDays(366));
        as(staffToken, json(post(URL), request("SICK", FRIDAY, "MORNING", FRIDAY.plusDays(3), "FULL")))
                .andExpect(jsonPath("$.code").value("LEAVE_HALF_DAY_INVALID"));

        leaveType("OFF", false, null);
        leaveType("MAX", true, new BigDecimal("2.0"));
        assertSubmit("409 LEAVE_TYPE_INACTIVE", prefix + "_OFF", FRIDAY, FRIDAY);
        assertSubmit("400 LEAVE_MAX_DAYS_EXCEEDED", prefix + "_MAX", TODAY, TODAY.plusDays(2));
        as(staffToken, json(post(URL), request("SICK", FRIDAY, "FULL", FRIDAY, "FULL")
                .replace("\"leaveTypeId\": " + typeId("SICK"), "\"leaveTypeId\": 999999999")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("LEAVE_TYPE_NOT_FOUND"));

        // Nghỉ ốm khai sau trong 30 ngày thì được
        submit(staffToken, "SICK", TODAY.minusDays(28), TODAY.minusDays(28));

        jdbc.sql("UPDATE hrm.employees SET hire_date = DATE '2036-03-12' WHERE id = :id").param("id", staffId).update();
        assertSubmit("400 LEAVE_BEFORE_HIRE_DATE", "SICK", LocalDate.of(2036, 3, 11), FRIDAY);
        jdbc.sql("UPDATE hrm.employees SET status = 'RESIGNED' WHERE id = :id").param("id", staffId).update();
        assertSubmit("409 LEAVE_EMPLOYEE_NOT_WORKING", "SICK", FRIDAY, FRIDAY);
        as(staffToken, get(URL + "/me")).andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void accountWithoutProfile() throws Exception {
        String token = loginNow(testUsers.create("EMPLOYEE"));
        as(token, json(post(URL), request("SICK", FRIDAY, "FULL", FRIDAY, "FULL")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("LEAVE_EMPLOYEE_NOT_LINKED"));
        as(token, get(URL)).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
    }

    // ================================================================= đồng thời

    @Test
    @DisplayName("Hai đơn khác ngày gửi cùng lúc, tổng vượt quỹ: đúng một đơn được, đơn kia 409 thiếu phép")
    void concurrentSubmitsShareOneBalance() throws Exception {
        List<String> outcomes = race(List.of(
                () -> as(staffToken, json(post(URL), request("ANNUAL", LocalDate.of(2036, 6, 2), "FULL",
                        LocalDate.of(2036, 6, 13), "FULL"))),
                () -> as(staffToken, json(post(URL), request("ANNUAL", LocalDate.of(2036, 8, 4), "FULL",
                        LocalDate.of(2036, 8, 15), "FULL")))));

        assertThat(outcomes).containsExactlyInAnyOrder("201", "409 LEAVE_BALANCE_INSUFFICIENT");
        assertThat(balanceOf(staffId)).isEqualTo("0/10");
        assertThat(count("leave_requests", staffId)).isEqualTo(1);
    }

    @Test
    @DisplayName("Quỹ đã có sẵn và vừa bị đơn khác đổi: lượt gửi sau vẫn đọc số mới")
    void concurrentSubmitsOnExistingBalance() throws Exception {
        submit(staffToken, "ANNUAL", FRIDAY, FRIDAY);
        List<String> outcomes = race(List.of(
                () -> as(staffToken, json(post(URL), request("ANNUAL", LocalDate.of(2036, 6, 2), "FULL",
                        LocalDate.of(2036, 6, 10), "FULL"))),
                () -> as(staffToken, json(post(URL), request("ANNUAL", LocalDate.of(2036, 8, 4), "FULL",
                        LocalDate.of(2036, 8, 12), "FULL")))));

        assertThat(outcomes).containsExactlyInAnyOrder("201", "409 LEAVE_BALANCE_INSUFFICIENT");
        assertThat(balanceOf(staffId)).isEqualTo("0/8");
    }

    @Test
    @DisplayName("Bấm đúp nút gửi: một đơn được, đơn kia 409 trùng ngày chứ không phải lỗi deadlock")
    void doubleClickSubmit() throws Exception {
        for (int week = 0; week < 3; week++) {
            LocalDate day = FRIDAY.plusWeeks(week);
            String body = request("SICK", day, "FULL", day, "FULL");
            assertThat(race(List.of(() -> as(staffToken, json(post(URL), body)),
                    () -> as(staffToken, json(post(URL), body)))))
                    .containsExactlyInAnyOrder("201", "409 LEAVE_REQUEST_OVERLAP");
        }
    }

    // ================================================================= xem

    @Test
    @DisplayName("Chi tiết: chủ đơn, người duyệt, người có leave:read trong phạm vi; đồng nghiệp nhận 404")
    void detailVisibility() throws Exception {
        TestUsers.Created peer = testUsers.create("EMPLOYEE");
        employee("03", "Đồng nghiệp", peer.id(), department);
        long id = submit(staffToken, "ANNUAL", FRIDAY, FRIDAY);

        for (String token : List.of(staffToken, headToken, hrToken)) {
            as(token, get(URL + "/" + id)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.request.reason").value("Chuyện riêng bí mật"))
                    .andExpect(jsonPath("$.steps.length()").value(2))
                    .andExpect(jsonPath("$.steps[0].approverNames[0]").value("Trưởng " + prefix))
                    .andExpect(jsonPath("$.steps[0].decision").isEmpty())
                    .andExpect(jsonPath("$.steps[1].approverNames").isEmpty());
        }
        as(loginNow(peer), get(URL + "/" + id)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("LEAVE_REQUEST_NOT_FOUND"));
        as(staffToken, get(URL + "/999999999")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Danh sách theo phạm vi và trạng thái; lý do chỉ hiện với đơn của chính mình")
    void scopedList() throws Exception {
        TestUsers.Created other = testUsers.create("EMPLOYEE");
        employee("04", "Phòng khác", other.id(), department("D2"));
        long mine = submit(staffToken, "ANNUAL", FRIDAY, FRIDAY);
        long outside = submit(loginNow(other), "SICK", FRIDAY, FRIDAY);

        as(staffToken, get(URL)).andExpect(jsonPath("$.content[*].id").value((int) mine))
                .andExpect(jsonPath("$.content[0].reason").value("Chuyện riêng bí mật"));
        as(headToken, get(URL)).andExpect(jsonPath("$.content[*].id").value((int) mine))
                .andExpect(jsonPath("$.content[0].reason").isEmpty());
        as(headToken, get(URL).param("status", "APPROVED")).andExpect(jsonPath("$.totalElements").value(0));
        String all = body(as(hrToken, get(URL).param("status", "PENDING").param("size", "100"))
                .andExpect(status().isOk()));
        assertThat(com.jayway.jsonpath.JsonPath.<List<Integer>>read(all, "$.content[*].id"))
                .contains((int) mine, (int) outside);
        as(hrToken, get(URL).param("status", "KHONG_CO")).andExpect(status().isBadRequest());
        as(staffToken, get(URL + "/me").param("size", "1")).andExpect(jsonPath("$.content[0].id").value((int) mine));
    }

    // ================================================================= rút đơn

    @Test
    @DisplayName("Rút đơn: trả phép ngay, gửi lại được cùng ngày; rút lần hai 409; người khác 404")
    void cancel() throws Exception {
        long id = submit(staffToken, "ANNUAL", FRIDAY, FRIDAY);
        as(headToken, post(URL + "/" + id + "/cancel")).andExpect(status().isNotFound());

        as(staffToken, post(URL + "/" + id + "/cancel")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        assertThat(balanceOf(staffId)).isEqualTo("0/0");
        assertThat(balanceTransactions(id)).containsExactly("HOLD:1", "RELEASE:1");
        as(staffToken, post(URL + "/" + id + "/cancel")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LEAVE_REQUEST_NOT_PENDING"));
        long sick = submit(staffToken, "SICK", FRIDAY, FRIDAY);
        as(staffToken, post(URL + "/" + sick + "/cancel")).andExpect(status().isOk());
    }

    // ================================================================= tiện ích

    private void assertSubmit(String expected, String type, LocalDate start, LocalDate end) throws Exception {
        assertThat(outcome(as(staffToken, json(post(URL), request(type, start, "FULL", end, "FULL")))))
                .isEqualTo(expected);
    }

    /** Access token chỉ hợp lệ quanh giờ thật nên đăng nhập bằng giờ thật rồi quay lại ngày của bộ test. */
    private String loginNow(TestUsers.Created user) throws Exception {
        java.time.Instant test = clock.instant();
        clock.setInstant(java.time.Instant.now());
        String token = login(user.email());
        clock.setInstant(test);
        return token;
    }

    private void holiday(LocalDate date) {
        jdbc.sql("""
                INSERT INTO hrm.holidays (company_id, holiday_date, name) VALUES (:c, :d, 'Lễ thử')
                ON CONFLICT DO NOTHING
                """).param("c", companyId).param("d", date).update();
    }

    private long count(String table, long employeeId) {
        return jdbc.sql("SELECT count(*) FROM hrm." + table + " WHERE employee_id = :e").param("e", employeeId)
                .query(Long.class).single();
    }
}
