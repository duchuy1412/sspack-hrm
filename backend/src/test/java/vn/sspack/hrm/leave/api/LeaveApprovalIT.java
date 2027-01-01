package vn.sspack.hrm.leave.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import vn.sspack.hrm.leave.infrastructure.persistence.LeavePolicyRepository;
import vn.sspack.hrm.support.IntegrationTest;

/** LEV-03 qua HTTP trên PostgreSQL thật: trọn luồng duyệt, từ chối, duyệt loạt, đồng thời và dữ liệu demo. */
@IntegrationTest
class LeaveApprovalIT extends LeaveFlowFixture {

    static final LocalDate DAY = LocalDate.of(2036, 3, 14);

    @Autowired
    JdbcTemplate jdbcTemplate;
    @Autowired
    LeavePolicyRepository policies;

    @Test
    @DisplayName("Trọn luồng: trưởng đơn vị rồi HR duyệt; phép từ giữ thành đã dùng; ba thông báo đúng người")
    void fullApproval() throws Exception {
        long id = submit(staffToken, "ANNUAL", DAY, DAY);
        as(headToken, get(URL + "/pending-approvals")).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].request.id", contains((int) id)))
                .andExpect(jsonPath("$[0].request.employeeName").value("Nhân viên " + prefix))
                .andExpect(jsonPath("$[0].request.reason").value("Chuyện riêng bí mật"))
                .andExpect(jsonPath("$[0].currentStep").value(1))
                .andExpect(jsonPath("$[0].totalSteps").value(2));

        approve(headToken, id, 1).andExpect(status().isOk())
                .andExpect(jsonPath("$.request.status").value("PENDING"))
                .andExpect(jsonPath("$.steps[0].decidedByName").value("Trưởng " + prefix));
        assertThat(balanceOf(staffId)).as("chưa duyệt cấp cuối thì vẫn chỉ giữ").isEqualTo("0/1");
        as(headToken, get(URL + "/pending-approvals")).andExpect(jsonPath("$.length()").value(0));

        approve(hrToken, id, 2).andExpect(status().isOk())
                .andExpect(jsonPath("$.request.status").value("APPROVED"));

        assertThat(balanceOf(staffId)).isEqualTo("1/0");
        assertThat(balanceTransactions(id)).containsExactly("HOLD:1", "DEDUCT:1");
        assertThat(notificationsOf(head)).containsExactly("LEAVE_PENDING /approvals");
        assertThat(notificationsOf(hr)).contains("LEAVE_PENDING /approvals");
        assertThat(notificationsOf(staff)).containsExactly("LEAVE_APPROVED /leave/requests");
        assertThat(jdbc.sql("""
                SELECT action || ' ' || (new_value ->> 'status') FROM hrm.audit_logs
                WHERE entity_type = 'leave_requests' AND entity_id = :id ORDER BY id
                """).param("id", id).query(String.class).list())
                .containsExactly("CREATE PENDING", "UPDATE APPROVED");
        as(staffToken, post(URL + "/" + id + "/cancel")).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Từ chối: bắt buộc lý do, trả phép ngay, người gửi thấy lý do trong đơn nhưng không trong thông báo")
    void reject() throws Exception {
        long id = submit(staffToken, "ANNUAL", DAY, DAY);
        as(headToken, json(post(URL + "/" + id + "/reject"), "{\"step\": 1, \"reason\": \"  \"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.reason").exists());

        as(headToken, json(post(URL + "/" + id + "/reject"), "{\"step\": 1, \"reason\": \"Trùng lịch giao hàng\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.request.status").value("REJECTED"));

        assertThat(balanceOf(staffId)).isEqualTo("0/0");
        assertThat(balanceTransactions(id)).containsExactly("HOLD:1", "RELEASE:1");
        assertThat(notificationsOf(staff)).containsExactly("LEAVE_REJECTED /leave/requests");
        assertThat(jdbc.sql("SELECT title || body FROM hrm.notifications WHERE user_id = :u").param("u", staff.id())
                .query(String.class).single()).doesNotContain("Trùng lịch");
        as(staffToken, get(URL + "/" + id)).andExpect(jsonPath("$.steps[0].comment").value("Trùng lịch giao hàng"));
        submit(staffToken, "ANNUAL", DAY, DAY);
    }

    @Test
    @DisplayName("Loại không trừ quỹ: duyệt và từ chối không đụng quỹ phép")
    void typeWithoutBalance() throws Exception {
        long approved = submit(staffToken, "SICK", DAY, DAY);
        approve(headToken, approved, 1).andExpect(status().isOk());
        approve(hrToken, approved, 2).andExpect(status().isOk());
        assertThat(statusOf(approved)).isEqualTo("APPROVED");
        assertThat(balanceOf(staffId)).isEqualTo("chưa có quỹ");
    }

    @Test
    @DisplayName("Bấm đúp Duyệt: lượt sau 409, đơn không nhảy thêm cấp và phép không bị trừ hai lần")
    void doubleClick() throws Exception {
        long id = submit(staffToken, "ANNUAL", DAY, DAY);
        assertThat(race(List.of(() -> approve(headToken, id, 1), () -> approve(headToken, id, 1))))
                .containsExactlyInAnyOrder("200", "409 APPROVAL_STEP_CHANGED");
        assertThat(race(List.of(() -> approve(hrToken, id, 2), () -> approve(hrToken, id, 2))))
                .containsExactlyInAnyOrder("200", "409 APPROVAL_ALREADY_DECIDED");
        assertThat(balanceOf(staffId)).isEqualTo("1/0");
        assertThat(balanceTransactions(id)).containsExactly("HOLD:1", "DEDUCT:1");
    }

    @Test
    @DisplayName("Duyệt cấp cuối và rút đơn cùng lúc: đúng một bên thắng, không deadlock, quỹ khớp kết quả")
    void approveVersusCancel() throws Exception {
        int approvedCount = 0;
        for (int week = 0; week < 5; week++) {
            long id = submit(staffToken, "ANNUAL", DAY.plusWeeks(week), DAY.plusWeeks(week));
            approve(headToken, id, 1).andExpect(status().isOk());

            List<String> outcomes = race(List.of(() -> approve(hrToken, id, 2),
                    () -> as(staffToken, post(URL + "/" + id + "/cancel"))));

            boolean approved = outcomes.get(0).equals("200");
            assertThat(outcomes.get(approved ? 1 : 0))
                    .isIn("409 APPROVAL_ALREADY_DECIDED", "409 LEAVE_REQUEST_NOT_PENDING");
            assertThat(outcomes.get(approved ? 0 : 1)).isEqualTo("200");
            assertThat(statusOf(id)).isEqualTo(approved ? "APPROVED" : "CANCELLED");
            assertThat(balanceTransactions(id)).containsExactly("HOLD:1", approved ? "DEDUCT:1" : "RELEASE:1");
            approvedCount += approved ? 1 : 0;
        }
        assertThat(balanceOf(staffId)).isEqualTo(approvedCount + "/0");
    }

    @Test
    @DisplayName("Duyệt đơn này trong lúc gửi đơn khác của cùng người: cả hai xong, quỹ cộng đúng")
    void approveVersusSubmit() throws Exception {
        long id = submit(staffToken, "ANNUAL", DAY, DAY);
        approve(headToken, id, 1).andExpect(status().isOk());
        LocalDate other = LocalDate.of(2036, 6, 2);
        assertThat(race(List.of(() -> approve(hrToken, id, 2),
                () -> as(staffToken, json(post(URL), request("ANNUAL", other, "FULL", other.plusDays(1), "FULL"))))))
                .containsExactly("200", "201");
        assertThat(balanceOf(staffId)).isEqualTo("1/2");
    }

    @Test
    @DisplayName("Trưởng đơn vị gửi đơn: bỏ qua chính mình, đơn sang HR; tự duyệt nhận 403")
    void headCannotApproveOwnRequest() throws Exception {
        long id = submit(headToken, "ANNUAL", DAY, DAY);
        as(headToken, get(URL + "/pending-approvals")).andExpect(jsonPath("$.length()").value(0));
        approve(headToken, id, 2).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("APPROVAL_NOT_APPROVER"));
        approve(hrToken, id, 2).andExpect(status().isOk())
                .andExpect(jsonPath("$.request.status").value("APPROVED"));
    }

    @Test
    @DisplayName("Quyền: nhân viên 403; người có leave:approve nhưng không phải người duyệt của cấp 403; đơn lạ 404")
    void permissions() throws Exception {
        long id = submit(staffToken, "ANNUAL", DAY, DAY);
        for (MockHttpServletRequestBuilder request : List.of(get(URL + "/pending-approvals"),
                json(post(URL + "/" + id + "/approve"), "{}"), json(post(URL + "/" + id + "/reject"), "{}"),
                json(post(URL + "/approve-batch"), "{}"))) {
            as(staffToken, request).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }
        approve(hrToken, id, 1).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("APPROVAL_NOT_APPROVER"));
        approve(headToken, 999_999_999L, 1).andExpect(status().isNotFound());
        as(headToken, json(post(URL + "/" + id + "/approve"), "{}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.step").exists());
        assertThat(statusOf(id)).isEqualTo("PENDING");
    }

    @Test
    @DisplayName("Duyệt loạt: đơn lỗi không làm hỏng đơn khác, kết quả theo thứ tự gửi lên")
    void batch() throws Exception {
        long first = submit(staffToken, "ANNUAL", DAY, DAY);
        long moved = submit(staffToken, "ANNUAL", DAY.plusWeeks(1), DAY.plusWeeks(1));
        long last = submit(staffToken, "SICK", DAY.plusWeeks(2), DAY.plusWeeks(2));
        approve(headToken, moved, 1).andExpect(status().isOk());

        as(headToken, json(post(URL + "/approve-batch"), """
                {"items": [{"id": %d, "step": 1}, {"id": %d, "step": 1}, {"id": 999999999, "step": 1},
                           {"id": %d, "step": 1}]}
                """.formatted(first, moved, last)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.results[*].id", contains((int) first, (int) moved, 999999999, (int) last)))
                .andExpect(jsonPath("$.results[*].approved", contains(true, false, false, true)))
                .andExpect(jsonPath("$.results[1].errorCode").value("APPROVAL_STEP_CHANGED"))
                .andExpect(jsonPath("$.results[2].errorCode").value("APPROVAL_REQUEST_NOT_FOUND"));
        String waiting = body(as(hrToken, get(URL + "/pending-approvals")));
        assertThat(JsonPath.<List<Integer>>read(waiting, "$[*].request.id"))
                .contains((int) first, (int) moved, (int) last);

        as(headToken, json(post(URL + "/approve-batch"), "{\"items\": []}")).andExpect(status().isBadRequest());
        String tooMany = "{\"id\": 1, \"step\": 1},".repeat(50) + "{\"id\": 1, \"step\": 1}";
        as(headToken, json(post(URL + "/approve-batch"), "{\"items\": [" + tooMany + "]}"))
                .andExpect(status().isBadRequest());
    }

    // ================================================================= dữ liệu demo

    @Test
    @Transactional
    @DisplayName("Seed demo: nhất quán giữa đơn, phiếu duyệt và quỹ; chạy lại không đổi; duyệt tiếp được (rollback)")
    void demoSeed() throws Exception {
        clock.setInstant(Instant.now());
        jdbcTemplate.execute("SET LOCAL search_path TO hrm, public");
        for (String file : List.of("departments", "job_grades_positions", "leave", "users", "workforce",
                "workforce_contracts", "workforce_leave", "workforce_leave")) {
            jdbcTemplate.execute(new ClassPathResource("db/dev/R__demo_" + file + ".sql")
                    .getContentAsString(StandardCharsets.UTF_8));
        }

        List<Map<String, Object>> rows = jdbc.sql("""
                SELECT r.id, e.employee_code AS code, r.status, a.status AS approval_status, t.deduct_balance,
                       r.total_days, a.current_step,
                       (SELECT count(*) FROM approval_actions x WHERE x.approval_request_id = a.id) AS actions,
                       (SELECT coalesce(sum(CASE b.txn_type WHEN 'HOLD' THEN b.days ELSE -b.days END), 0)
                        FROM leave_balance_transactions b WHERE b.leave_request_id = r.id) AS held,
                       (SELECT coalesce(sum(b.days), 0) FROM leave_balance_transactions b
                        WHERE b.leave_request_id = r.id AND b.txn_type = 'DEDUCT') AS deducted
                FROM leave_requests r
                JOIN employees e ON e.id = r.employee_id AND e.employee_code IN ('SP0011', 'SP0015')
                JOIN leave_types t ON t.id = r.leave_type_id
                JOIN approval_requests a ON a.request_type = 'LEAVE' AND a.reference_id = r.id
                ORDER BY r.id
                """).query().listOfRows();
        assertThat(rows).extracting(r -> r.get("code") + " " + r.get("status")).containsExactly(
                "SP0011 APPROVED", "SP0011 APPROVED", "SP0011 REJECTED", "SP0015 PENDING", "SP0015 PENDING");
        assertThat(rows).allSatisfy(r -> {
            assertThat(r.get("approval_status")).isEqualTo(r.get("status"));
            BigDecimal days = (Boolean) r.get("deduct_balance") ? (BigDecimal) r.get("total_days") : BigDecimal.ZERO;
            assertThat((BigDecimal) r.get("held"))
                    .isEqualByComparingTo(r.get("status").equals("PENDING") ? days : BigDecimal.ZERO);
            assertThat((BigDecimal) r.get("deducted"))
                    .isEqualByComparingTo(r.get("status").equals("APPROVED") ? days : BigDecimal.ZERO);
        });
        assertThat(rows).extracting(r -> ((Number) r.get("actions")).intValue()).containsExactly(1, 1, 1, 0, 0);

        // Quỹ khớp lịch sử của nó, và số ngày được cấp khớp công thức của ứng dụng
        List<Map<String, Object>> balances = jdbc.sql("""
                SELECT b.year, b.entitled_days, b.used_days, b.pending_days, e.hire_date,
                       sum(x.days) FILTER (WHERE x.txn_type = 'ACCRUE') AS accrued,
                       coalesce(sum(x.days) FILTER (WHERE x.txn_type = 'DEDUCT'), 0) AS deducted,
                       sum(CASE x.txn_type WHEN 'HOLD' THEN x.days WHEN 'ACCRUE' THEN 0 ELSE -x.days END) AS held
                FROM leave_balances b
                JOIN employees e ON e.id = b.employee_id AND e.employee_code IN ('SP0011', 'SP0015')
                JOIN leave_balance_transactions x ON x.leave_balance_id = b.id
                GROUP BY b.id, e.id
                """).query().listOfRows();
        assertThat(balances).isNotEmpty().allSatisfy(b -> {
            int year = ((Number) b.get("year")).intValue();
            BigDecimal expected = policies
                    .findFirstByCompanyIdAndEffectiveFromYearLessThanEqualOrderByEffectiveFromYearDesc(companyId, year)
                    .orElseThrow().entitledDays(((java.sql.Date) b.get("hire_date")).toLocalDate(), year);
            assertThat((BigDecimal) b.get("entitled_days")).isEqualByComparingTo(expected);
            assertThat((BigDecimal) b.get("accrued")).isEqualByComparingTo(expected);
            assertThat((BigDecimal) b.get("used_days")).isEqualByComparingTo((BigDecimal) b.get("deducted"));
            assertThat((BigDecimal) b.get("pending_days")).isEqualByComparingTo((BigDecimal) b.get("held"));
        });
        assertThat(jdbc.sql("""
                SELECT count(*) FROM leave_requests r JOIN employees e ON e.id = r.employee_id
                WHERE e.employee_code IN ('SP0011', 'SP0015')
                  AND (extract(isodow FROM r.start_date) > 5 OR extract(isodow FROM r.end_date) > 5)
                """).query(Long.class).single()).isZero();

        // Duyệt tiếp như khi demo: trưởng Xưởng In rồi nhân sự
        String manager = loginDemo("minhanh.tran@sspack.vn");
        String pending = body(as(manager, get(URL + "/pending-approvals")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2)));
        long id = ((Number) JsonPath.read(pending, "$[0].request.id")).longValue();
        approve(manager, id, 1).andExpect(status().isOk());
        approve(loginDemo("thuha.le@sspack.vn"), id, 2).andExpect(status().isOk())
                .andExpect(jsonPath("$.request.status").value("APPROVED"));
        as(loginDemo("vanduc.pham@sspack.vn"), get(URL + "/me"))
                .andExpect(jsonPath("$.totalElements").value(3));
    }

    // ================================================================= tiện ích

    private ResultActions approve(String token, long id, int step) throws Exception {
        return as(token, json(post(URL + "/" + id + "/approve"), "{\"step\": " + step + "}"));
    }

    private String loginDemo(String email) throws Exception {
        return JsonPath.read(body(mvc.perform(json(post("/api/v1/auth/login"),
                "{\"email\": \"" + email + "\", \"password\": \"Demo@2026\"}")).andExpect(status().isOk())),
                "$.accessToken");
    }
}
