package vn.sspack.hrm.platform.api.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import vn.sspack.hrm.support.IntegrationTest;
import vn.sspack.hrm.support.MutableClock;
import vn.sspack.hrm.support.TestUsers;

/** PLT-06 qua HTTP thật: quyền, đọc và lưu cấu hình, kiểm tra dữ liệu, audit. Chỉ sửa loại đơn REQUISITION. */
@IntegrationTest
class ApprovalWorkflowIT {

    static final String URL = "/api/v1/approval-workflows";

    @Autowired
    MockMvc mvc;

    @Autowired
    TestUsers testUsers;

    @Autowired
    MutableClock clock;

    @Autowired
    JdbcClient jdbc;

    String hrToken;
    long hrId;
    long hrRoleId;

    @BeforeEach
    void setUp() throws Exception {
        clock.setInstant(Instant.now());
        jdbc.sql("DELETE FROM hrm.approval_workflows WHERE request_type = 'REQUISITION'").update();
        TestUsers.Created hr = testUsers.create("HR");
        hrId = hr.id();
        hrToken = login(hr.email());
        hrRoleId = jdbc.sql("SELECT id FROM hrm.roles WHERE code = 'HR'").query(Long.class).single();
    }

    @Test
    @DisplayName("Không có approval:configure: 403 ở mọi endpoint, kể cả Admin; chưa đăng nhập: 401")
    void requiresPermission() throws Exception {
        String adminToken = login(testUsers.create("ADMIN", "MANAGER").email());
        for (MockHttpServletRequestBuilder request : List.of(
                get(URL), get(URL + "/approver-options"), put(URL + "/LEAVE")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))) {
            mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Liệt kê mọi loại đơn; đơn nghỉ có sẵn luồng trưởng đơn vị rồi HR")
    void listsSeededAndUnconfiguredTypes() throws Exception {
        authed(get(URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$[0].requestType").value("LEAVE"))
                .andExpect(jsonPath("$[0].configured").value(true))
                .andExpect(jsonPath("$[0].active").value(true))
                .andExpect(jsonPath("$[0].steps.length()").value(2))
                .andExpect(jsonPath("$[0].steps[0].approverType").value("DEPARTMENT_HEAD"))
                .andExpect(jsonPath("$[0].steps[1].approverType").value("ROLE"))
                .andExpect(jsonPath("$[0].steps[1].roleName").value("Nhân sự"))
                .andExpect(jsonPath("$[1].requestType").value("LEAVE_CANCEL"))
                .andExpect(jsonPath("$[4].requestType").value("REQUISITION"))
                .andExpect(jsonPath("$[4].configured").value(false))
                .andExpect(jsonPath("$[4].version").doesNotExist());
    }

    @Test
    @DisplayName("Lựa chọn người duyệt: vai trò và tài khoản ACTIVE, không lộ thông tin khác")
    void approverOptions() throws Exception {
        TestUsers.Created locked = testUsers.create("EMPLOYEE");
        testUsers.setStatus(locked.id(), "LOCKED");

        authed(get(URL + "/approver-options"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles[*].code", hasItem("HR")))
                .andExpect(jsonPath("$.users[*].id", hasItem((int) hrId)))
                .andExpect(jsonPath("$.users[*].email", not(hasItem(locked.email()))))
                .andExpect(jsonPath("$.users[0].length()").value(2))
                .andExpect(jsonPath("$.roles[0].length()").value(3));
    }

    @Test
    @DisplayName("Cấu hình lần đầu, sửa bớt và đổi cấp; mỗi lần một dòng audit đọc được")
    void createsThenUpdates() throws Exception {
        String created = save("""
                {"name": " Duyệt tuyển dụng ", "active": true, "steps": [
                  {"stepOrder": 2, "approverType": "ROLE", "roleId": %d},
                  {"stepOrder": 1, "approverType": "DIRECT_MANAGER", "roleId": 999},
                  {"stepOrder": 3, "approverType": "USER", "userId": %d}]}
                """.formatted(hrRoleId, hrId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(true))
                .andExpect(jsonPath("$.name").value("Duyệt tuyển dụng"))
                .andExpect(jsonPath("$.steps[0].approverType").value("DIRECT_MANAGER"))
                .andExpect(jsonPath("$.steps[0].roleId").doesNotExist())
                .andExpect(jsonPath("$.steps[2].userId").value(hrId))
                .andExpect(jsonPath("$.steps[2].userEmail").exists())
                .andReturn().getResponse().getContentAsString();
        int version = JsonPath.read(created, "$.version");

        save("""
                {"name": "Duyệt tuyển dụng", "active": false, "version": %d, "steps": [
                  {"stepOrder": 1, "approverType": "USER", "userId": %d},
                  {"stepOrder": 2, "approverType": "DEPARTMENT_HEAD"}]}
                """.formatted(version, hrId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(version + 1));

        authed(get(URL))
                .andExpect(jsonPath("$[4].active").value(false))
                .andExpect(jsonPath("$[4].steps.length()").value(2))
                .andExpect(jsonPath("$[4].steps[0].approverType").value("USER"))
                .andExpect(jsonPath("$[4].steps[1].approverType").value("DEPARTMENT_HEAD"));

        List<String> audit = jdbc.sql("""
                        SELECT action || ' ' || new_value::text FROM hrm.audit_logs
                        WHERE entity_type = 'approval_workflows' AND user_id = :u ORDER BY id
                        """).param("u", hrId).query(String.class).list();
        assertThat(audit).hasSize(2);
        assertThat(audit.get(0)).startsWith("CREATE").contains("2. ROLE Nhân sự");
        assertThat(audit.get(1)).startsWith("UPDATE").contains("2. DEPARTMENT_HEAD");
    }

    @Test
    @DisplayName("Bản sửa cũ hoặc cấu hình lần đầu trùng: 409")
    void staleVersionIsRejected() throws Exception {
        String body = """
                {"name": "Luồng", "active": true, "version": %s,
                 "steps": [{"stepOrder": 1, "approverType": "DEPARTMENT_HEAD"}]}
                """;
        save(body.formatted("7")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        save(body.formatted("null")).andExpect(status().isOk());
        save(body.formatted("null")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
    }

    @Test
    @DisplayName("Kiểm tra dữ liệu: số cấp, thứ tự, vai trò và tài khoản phải có thật")
    void validation() throws Exception {
        save("{\"name\": \"\", \"steps\": []}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.name").exists())
                .andExpect(jsonPath("$.errors.active").exists())
                .andExpect(jsonPath("$.errors.steps").exists());

        String head = "{\"stepOrder\": %d, \"approverType\": \"DEPARTMENT_HEAD\"}";
        expectStepError("VALIDATION_FAILED", head.formatted(1) + "," + head.formatted(2) + "," + head.formatted(3)
                + "," + head.formatted(4));
        expectStepError("APPROVAL_STEP_ORDER_INVALID", head.formatted(1) + "," + head.formatted(3));
        expectStepError("APPROVAL_STEP_ORDER_INVALID", head.formatted(1) + "," + head.formatted(1));
        expectStepError("APPROVAL_STEP_ROLE_REQUIRED", "{\"stepOrder\": 1, \"approverType\": \"ROLE\"}");
        expectStepError("APPROVAL_STEP_USER_REQUIRED", "{\"stepOrder\": 1, \"approverType\": \"USER\"}");
        expectStepError("APPROVAL_STEP_ROLE_UNKNOWN",
                "{\"stepOrder\": 1, \"approverType\": \"ROLE\", \"roleId\": 999999}");
        expectStepError("APPROVAL_STEP_USER_UNKNOWN",
                "{\"stepOrder\": 1, \"approverType\": \"USER\", \"userId\": 999999}");

        TestUsers.Created disabled = testUsers.create();
        testUsers.setStatus(disabled.id(), "DISABLED");
        expectStepError("APPROVAL_STEP_USER_UNKNOWN",
                "{\"stepOrder\": 1, \"approverType\": \"USER\", \"userId\": " + disabled.id() + "}");

        authed(put(URL + "/NGHI_MAT").contentType(MediaType.APPLICATION_JSON).content("""
                {"name": "x", "active": true, "steps": [{"stepOrder": 1, "approverType": "DEPARTMENT_HEAD"}]}
                """)).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Vai trò và tài khoản của công ty khác bị từ chối như không tồn tại")
    void otherCompanyTargetsAreUnknown() throws Exception {
        String code = "C" + UUID.randomUUID().toString().substring(0, 8);
        long company = jdbc.sql("INSERT INTO hrm.companies (code, name, region_wage) VALUES (:c, 'Khác', 1) RETURNING id")
                .param("c", code).query(Long.class).single();
        long role = jdbc.sql("""
                        INSERT INTO hrm.roles (company_id, code, name, data_scope) VALUES (:c, 'X', 'X', 'SELF')
                        RETURNING id
                        """).param("c", company).query(Long.class).single();
        long user = jdbc.sql("""
                        INSERT INTO hrm.users (company_id, email, password_hash) VALUES (:c, :e, 'x') RETURNING id
                        """).param("c", company).param("e", code + "@khac.vn").query(Long.class).single();

        expectStepError("APPROVAL_STEP_ROLE_UNKNOWN",
                "{\"stepOrder\": 1, \"approverType\": \"ROLE\", \"roleId\": " + role + "}");
        expectStepError("APPROVAL_STEP_USER_UNKNOWN",
                "{\"stepOrder\": 1, \"approverType\": \"USER\", \"userId\": " + user + "}");
    }

    @Test
    @DisplayName("Vai trò đang dùng trong luồng duyệt không xóa được")
    void roleInWorkflowCannotBeDeleted() throws Exception {
        long role = jdbc.sql("""
                        INSERT INTO hrm.roles (company_id, code, name, data_scope)
                        SELECT id, :code, 'Giám đốc', 'ALL' FROM hrm.companies WHERE code = 'SSPACK' RETURNING id
                        """).param("code", "GD_" + UUID.randomUUID().toString().substring(0, 6).toUpperCase())
                .query(Long.class).single();
        save("""
                {"name": "Luồng", "active": true,
                 "steps": [{"stepOrder": 1, "approverType": "ROLE", "roleId": %d}]}
                """.formatted(role)).andExpect(status().isOk());

        mvc.perform(delete("/api/v1/roles/" + role)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + login(testUsers.create("ADMIN").email())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROLE_USED_BY_APPROVAL_WORKFLOW"));
    }

    // ================================================================= tiện ích

    private void expectStepError(String code, String steps) throws Exception {
        save("{\"name\": \"Luồng\", \"active\": true, \"steps\": [" + steps + "]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(code));
    }

    private ResultActions save(String body) throws Exception {
        return authed(put(URL + "/REQUISITION").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions authed(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + hrToken));
    }

    private String login(String email) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
                        {"email": "%s", "password": "%s"}
                        """.formatted(email, TestUsers.PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }
}
