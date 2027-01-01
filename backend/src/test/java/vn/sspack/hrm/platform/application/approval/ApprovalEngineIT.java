package vn.sspack.hrm.platform.application.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import vn.sspack.hrm.platform.application.approval.ApprovalGateway.Decision;
import vn.sspack.hrm.platform.application.approval.ApprovalGateway.PendingApproval;
import vn.sspack.hrm.platform.application.approval.ApprovalGateway.StepProgress;
import vn.sspack.hrm.platform.application.approval.ApprovalWorkflowViews.SaveWorkflowCommand;
import vn.sspack.hrm.platform.application.approval.ApprovalWorkflowViews.StepCommand;
import vn.sspack.hrm.platform.domain.approval.ApproverType;
import vn.sspack.hrm.shared.api.RequestActor;
import vn.sspack.hrm.shared.error.ApiException;
import vn.sspack.hrm.support.IntegrationTest;
import vn.sspack.hrm.support.MutableClock;
import vn.sspack.hrm.support.TestUsers;

/**
 * PLT-06: bộ máy phê duyệt trên PostgreSQL thật. Dùng loại đơn PROFILE_CHANGE để tự do đổi cấu hình mà không ảnh
 * hưởng luồng mặc định của đơn nghỉ trong các lớp test khác.
 */
@IntegrationTest
@RecordApplicationEvents
class ApprovalEngineIT {

    static final ApprovalRequestType TYPE = ApprovalRequestType.PROFILE_CHANGE;
    static final AtomicLong REFERENCES = new AtomicLong(System.nanoTime());

    @Autowired
    ApprovalGateway gateway;

    @Autowired
    ApprovalWorkflowService workflowService;

    @Autowired
    TransactionTemplate tx;

    @Autowired
    ApplicationEvents events;

    @Autowired
    TestUsers testUsers;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    MutableClock clock;

    long companyId;
    long department;
    long requester;
    long requesterEmployee;
    long head;
    long headEmployee;
    long reference;

    @BeforeEach
    void setUp() {
        clock.setInstant(Instant.now());
        companyId = jdbc.sql("SELECT id FROM hrm.companies WHERE code = 'SSPACK'").query(Long.class).single();
        department = insertDepartment();
        requester = user("EMPLOYEE");
        head = user("MANAGER");
        requesterEmployee = insertEmployee(requester);
        headEmployee = insertEmployee(head);
        jdbc.sql("UPDATE hrm.departments SET head_employee_id = :h WHERE id = :d")
                .param("h", headEmployee).param("d", department).update();
        reference = REFERENCES.incrementAndGet();
    }

    // ================================================================= luồng mặc định

    @Test
    @DisplayName("Luồng mặc định của đơn nghỉ: trưởng đơn vị rồi HR; phát sự kiện, ghi audit từng bước")
    void defaultLeaveWorkflow() {
        long hr = user("HR");
        reference = insertLeaveRequest();

        long id = submit(ApprovalRequestType.LEAVE);

        assertThat(pending(head, ApprovalRequestType.LEAVE)).singleElement().satisfies(p -> {
            assertThat(p.approvalRequestId()).isEqualTo(id);
            assertThat(p.referenceId()).isEqualTo(reference);
            assertThat(p.requesterUserId()).isEqualTo(requester);
            assertThat(p.currentStep()).isEqualTo(1);
            assertThat(p.totalSteps()).isEqualTo(2);
        });
        assertThat(pending(hr, ApprovalRequestType.LEAVE)).extracting(PendingApproval::referenceId)
                .doesNotContain(reference);

        decide(head, ApprovalRequestType.LEAVE, Decision.APPROVE, null);
        assertThat(pending(head, ApprovalRequestType.LEAVE)).isEmpty();
        assertThat(pending(hr, ApprovalRequestType.LEAVE)).extracting(PendingApproval::referenceId)
                .contains(reference);

        decide(hr, ApprovalRequestType.LEAVE, Decision.APPROVE, "Đồng ý");

        List<ApprovalStepStarted> started = events.stream(ApprovalStepStarted.class).toList();
        assertThat(started).extracting(ApprovalStepStarted::step).containsExactly(1, 2);
        assertThat(started.get(0).approverUserIds()).containsExactly(head);
        assertThat(started.get(1).approverUserIds()).contains(hr);
        assertThat(events.stream(ApprovalCompleted.class)).containsExactly(new ApprovalCompleted(companyId,
                ApprovalRequestType.LEAVE, reference, requester, true, hr, "Đồng ý"));

        List<StepProgress> progress = gateway.progress(companyId, ApprovalRequestType.LEAVE, reference).orElseThrow();
        assertThat(progress).extracting(StepProgress::decidedByUserId).containsExactly(head, hr);
        assertThat(progress).extracting(StepProgress::decision).containsOnly(Decision.APPROVE);
        assertThat(auditActions(id)).containsExactly("CREATE", "UPDATE", "UPDATE");
    }

    @Test
    void cancelWorkflowIsSeededToo() {
        submit(ApprovalRequestType.LEAVE_CANCEL);

        assertThat(pending(head, ApprovalRequestType.LEAVE_CANCEL)).hasSize(1);
    }

    // ================================================================= tìm người duyệt

    @Test
    @DisplayName("Quản lý trực tiếp; chưa khai báo, đã nghỉ việc hoặc bị khóa tài khoản thì dùng trưởng đơn vị")
    void directManagerFallsBackToDepartmentHead() {
        configure(step(ApproverType.DIRECT_MANAGER, null, null));
        submit(TYPE);
        assertThat(approversOfStep1()).containsExactly(head);

        long manager = user("MANAGER");
        long managerEmployee = insertEmployee(manager);
        jdbc.sql("UPDATE hrm.employees SET manager_id = :m WHERE id = :e")
                .param("m", managerEmployee).param("e", requesterEmployee).update();
        nextSubmit();
        assertThat(approversOfStep1()).containsExactly(manager);

        testUsers.setStatus(manager, "LOCKED");
        nextSubmit();
        assertThat(approversOfStep1()).containsExactly(head);

        testUsers.setStatus(manager, "ACTIVE");
        jdbc.sql("UPDATE hrm.employees SET status = 'RESIGNED' WHERE id = :e").param("e", managerEmployee).update();
        nextSubmit();
        assertThat(approversOfStep1()).containsExactly(head);
    }

    @Test
    @DisplayName("ROLE: mọi tài khoản ACTIVE có vai trò, trừ người gửi")
    void roleStepTakesActiveMembersExceptRequester() {
        long role = insertRole();
        long active = user();
        long locked = user();
        IntStream.of(0, 1, 2).forEach(i -> grant(role, new long[] {active, locked, requester}[i]));
        testUsers.setStatus(locked, "DISABLED");
        configure(step(ApproverType.ROLE, role, null));

        submit(TYPE);

        assertThat(approversOfStep1()).containsExactly(active);
    }

    @Test
    @DisplayName("Trưởng đơn vị không có tài khoản hoạt động: bỏ qua cấp; không cấp nào có ai: 422")
    void skipsUnstaffedStepsOrRefuses() {
        long person = user();
        testUsers.setStatus(head, "LOCKED");
        configure(step(ApproverType.DEPARTMENT_HEAD, null, null), step(ApproverType.USER, null, person));
        submit(TYPE);
        assertThat(pending(person, TYPE)).singleElement()
                .satisfies(p -> assertThat(p.currentStep()).isEqualTo(2));

        configure(step(ApproverType.DEPARTMENT_HEAD, null, null));
        reference = REFERENCES.incrementAndGet();
        assertCode("APPROVAL_NO_APPROVER", () -> submit(TYPE));
        assertThat(gateway.progress(companyId, TYPE, reference)).isEmpty();
    }

    @Test
    void headWithoutAccountMeansNobody() {
        jdbc.sql("UPDATE hrm.employees SET user_id = NULL WHERE id = :e").param("e", headEmployee).update();
        configure(step(ApproverType.DEPARTMENT_HEAD, null, null));

        assertCode("APPROVAL_NO_APPROVER", () -> submit(TYPE));
    }

    @Test
    @DisplayName("Người gửi không có hồ sơ nhân viên: cấp theo cơ cấu tổ chức coi như rỗng")
    void requesterWithoutProfile() {
        configure(step(ApproverType.DIRECT_MANAGER, null, null));
        requester = user("ADMIN");

        assertCode("APPROVAL_NO_APPROVER", () -> submit(TYPE));
    }

    // ================================================================= quyết định

    @Test
    @DisplayName("Từ chối: bắt buộc lý do, phát ApprovalCompleted; sau đó được gửi lại thành phiếu mới")
    void rejectThenResubmit() {
        configure(step(ApproverType.DEPARTMENT_HEAD, null, null));
        long first = submit(TYPE);
        assertCode("APPROVAL_ALREADY_SUBMITTED", () -> submit(TYPE));
        assertCode("APPROVAL_COMMENT_REQUIRED", () -> decide(head, TYPE, Decision.REJECT, " "));
        assertCode("APPROVAL_NOT_APPROVER", () -> decide(requester, TYPE, Decision.APPROVE, null));

        decide(head, TYPE, Decision.REJECT, "Sai thông tin");

        assertThat(events.stream(ApprovalCompleted.class)).singleElement().satisfies(e -> {
            assertThat(e.approved()).isFalse();
            assertThat(e.comment()).isEqualTo("Sai thông tin");
        });
        assertCode("APPROVAL_ALREADY_DECIDED", () -> decide(head, TYPE, Decision.APPROVE, null));

        long second = submit(TYPE);
        assertThat(second).isNotEqualTo(first);
        assertThat(gateway.progress(companyId, TYPE, reference).orElseThrow()).singleElement()
                .satisfies(s -> assertThat(s.decision()).as("tiến trình của phiếu mới nhất").isNull());
    }

    @Test
    @DisplayName("Người gửi rút đơn: không phát ApprovalCompleted, không còn chờ duyệt, có audit")
    void cancel() {
        configure(step(ApproverType.DEPARTMENT_HEAD, null, null));
        long id = submit(TYPE);
        assertCode("APPROVAL_NOT_REQUESTER", () -> cancel(head));

        cancel(requester);

        assertThat(pending(head, TYPE)).isEmpty();
        assertThat(events.stream(ApprovalCompleted.class)).isEmpty();
        assertThat(auditActions(id)).containsExactly("CREATE", "UPDATE");
        assertCode("APPROVAL_ALREADY_DECIDED", () -> decide(head, TYPE, Decision.APPROVE, null));
    }

    @Test
    void unknownRequestIsNotFound() {
        assertCode("APPROVAL_REQUEST_NOT_FOUND", () -> decide(head, TYPE, Decision.APPROVE, null));
        assertThat(gateway.progress(companyId, TYPE, reference)).isEmpty();
    }

    @Test
    void submitAndCancelNeedCallerTransaction() {
        assertThatThrownBy(() -> gateway.submit(actor(requester), TYPE, reference))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> gateway.cancel(actor(requester), TYPE, reference))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    @DisplayName("Danh sách chờ duyệt: cũ nhất trước")
    void pendingIsOldestFirst() {
        configure(step(ApproverType.DEPARTMENT_HEAD, null, null));
        submit(TYPE);
        long older = reference;
        clock.advance(Duration.ofMinutes(5));
        nextSubmit();

        assertThat(pending(head, TYPE)).extracting(PendingApproval::referenceId).containsExactly(older, reference);
    }

    @Test
    @DisplayName("Đổi cấu hình, kể cả tắt luồng: đơn đang chạy vẫn đi theo các cấp lúc gửi")
    void runningRequestIgnoresConfigurationChange() {
        long second = user();
        configure(step(ApproverType.DEPARTMENT_HEAD, null, null), step(ApproverType.USER, null, second));
        submit(TYPE);

        save(false, step(ApproverType.USER, null, requester));
        long running = reference;
        decide(head, TYPE, Decision.APPROVE, null);

        assertThat(pending(second, TYPE)).extracting(PendingApproval::referenceId).containsExactly(running);
        reference = REFERENCES.incrementAndGet();
        assertCode("APPROVAL_WORKFLOW_INACTIVE", () -> submit(TYPE));
    }

    // ================================================================= đồng thời

    @Test
    @DisplayName("Hai người cùng cấp cuối bấm cùng lúc: một người thắng, người sau nhận 409")
    void concurrentDecisionsOnLastStep() throws Exception {
        long[] pair = pairWithRole();
        configure(step(ApproverType.ROLE, pair[2], null));
        submit(TYPE);

        assertThat(raceCode(pair[0], pair[1])).isEqualTo("APPROVAL_ALREADY_DECIDED");

        StepProgress step = gateway.progress(companyId, TYPE, reference).orElseThrow().get(0);
        assertThat(step.decidedByUserId()).isEqualTo(pair[0]);
        assertThat(step.decision()).isEqualTo(Decision.APPROVE);
    }

    @Test
    @DisplayName("Còn cấp sau: người bấm sau nhận 409 vì đơn đã sang cấp khác, đơn không bị đẩy thêm cấp")
    void concurrentDecisionsOnMiddleStep() throws Exception {
        long[] pair = pairWithRole();
        configure(step(ApproverType.ROLE, pair[2], null), step(ApproverType.DEPARTMENT_HEAD, null, null));
        submit(TYPE);

        assertThat(raceCode(pair[0], pair[1])).isEqualTo("APPROVAL_STEP_CHANGED");

        assertThat(pending(head, TYPE)).singleElement().satisfies(p -> assertThat(p.currentStep()).isEqualTo(2));
    }

    /**
     * {@code winner} duyệt và giữ transaction; {@code loser} đã đọc phiếu ở trạng thái cũ rồi mới từ chối, phải đứng
     * chờ khóa dòng. Trả về mã lỗi của {@code loser}.
     */
    private String raceCode(long winner, long loser) throws Exception {
        CompletableFuture<String> second = new CompletableFuture<>();
        tx.executeWithoutResult(s -> {
            gateway.decide(actor(winner), TYPE, reference, 1, Decision.APPROVE, null);
            second.completeAsync(() -> {
                try {
                    tx.executeWithoutResult(inner -> {
                        assertThat(gateway.progress(companyId, TYPE, reference).orElseThrow().get(0).decision())
                                .isNull();
                        gateway.decide(actor(loser), TYPE, reference, 1, Decision.REJECT, "Không đồng ý");
                    });
                    return "KHÔNG LỖI";
                } catch (ApiException e) {
                    return e.code();
                }
            });
            awaitBlockedTransaction();
        });
        return second.get(20, TimeUnit.SECONDS);
    }

    private void awaitBlockedTransaction() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (jdbc.sql("SELECT count(*) FROM pg_locks WHERE NOT granted").query(Long.class).single() == 0) {
            assertThat(System.nanoTime()).as("người thứ hai phải chờ khóa dòng").isLessThan(deadline);
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    // ================================================================= tiện ích

    private long submit(ApprovalRequestType type) {
        return tx.execute(s -> gateway.submit(actor(requester), type, reference));
    }

    private void nextSubmit() {
        reference = REFERENCES.incrementAndGet();
        submit(TYPE);
    }

    private void decide(long userId, ApprovalRequestType type, Decision decision, String comment) {
        int step = jdbc.sql("SELECT current_step FROM hrm.approval_requests WHERE reference_id = :ref "
                        + "AND request_type = :type ORDER BY id DESC LIMIT 1")
                .param("ref", reference).param("type", type.name()).query(Integer.class).optional().orElse(1);
        gateway.decide(actor(userId), type, reference, step, decision, comment);
    }

    private void cancel(long userId) {
        tx.executeWithoutResult(s -> gateway.cancel(actor(userId), TYPE, reference));
    }

    private List<PendingApproval> pending(long userId, ApprovalRequestType type) {
        return gateway.pendingFor(companyId, userId, type);
    }

    private List<Long> approversOfStep1() {
        return gateway.progress(companyId, TYPE, reference).orElseThrow().get(0).approverUserIds();
    }

    private RequestActor actor(long userId) {
        return new RequestActor(companyId, userId, "127.0.0.1");
    }

    private static StepCommand step(ApproverType type, Long roleId, Long userId) {
        return new StepCommand(0, type, roleId, userId);
    }

    private void configure(StepCommand... steps) {
        save(true, steps);
    }

    private void save(boolean active, StepCommand... steps) {
        Integer version = workflowService.list(companyId).stream().filter(w -> w.requestType() == TYPE)
                .findFirst().orElseThrow().version();
        List<StepCommand> ordered = IntStream.range(0, steps.length).mapToObj(i -> new StepCommand(i + 1,
                steps[i].approverType(), steps[i].roleId(), steps[i].userId())).toList();
        workflowService.save(actor(head), TYPE, new SaveWorkflowCommand("Duyệt sửa hồ sơ", active, ordered, version));
    }

    private static void assertCode(String code, ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    private List<String> auditActions(long requestId) {
        return jdbc.sql("""
                        SELECT action FROM hrm.audit_logs
                        WHERE entity_type = 'approval_requests' AND entity_id = :id ORDER BY id
                        """).param("id", requestId).query(String.class).list();
    }

    private long user(String... roles) {
        return testUsers.create(roles).id();
    }

    /** Hai tài khoản cùng một vai trò mới: [người 1, người 2, mã vai trò]. */
    private long[] pairWithRole() {
        long role = insertRole();
        long first = user();
        long second = user();
        grant(role, first);
        grant(role, second);
        return new long[] {first, second, role};
    }

    private long insertRole() {
        return jdbc.sql("""
                        INSERT INTO hrm.roles (company_id, code, name, data_scope)
                        VALUES (:c, :code, 'Vai trò thử', 'SELF') RETURNING id
                        """).param("c", companyId).param("code", code()).query(Long.class).single();
    }

    private void grant(long roleId, long userId) {
        jdbc.sql("INSERT INTO hrm.user_roles (user_id, role_id) VALUES (:u, :r)")
                .param("u", userId).param("r", roleId).update();
    }

    private long insertDepartment() {
        long id = jdbc.sql("""
                        INSERT INTO hrm.departments (company_id, code, name, path)
                        VALUES (:c, :code, 'Phòng thử', '/') RETURNING id
                        """).param("c", companyId).param("code", code()).query(Long.class).single();
        jdbc.sql("UPDATE hrm.departments SET path = '/' || id || '/' WHERE id = :id").param("id", id).update();
        return id;
    }

    private long insertEmployee(long userId) {
        return jdbc.sql("""
                        INSERT INTO hrm.employees (company_id, user_id, employee_code, full_name, department_id,
                                                   hire_date, status)
                        VALUES (:c, :u, :code, 'Nhân viên thử', :d, DATE '2024-01-02', 'ACTIVE') RETURNING id
                        """).param("c", companyId).param("u", userId).param("code", code())
                .param("d", department).query(Long.class).single();
    }

    /** Module leave nghe sự kiện của loại LEAVE nên phiếu phải trỏ tới đơn có thật (loại không trừ quỹ). */
    private long insertLeaveRequest() {
        return jdbc.sql("""
                        INSERT INTO hrm.leave_requests
                            (company_id, employee_id, leave_type_id, start_date, end_date, total_days)
                        SELECT :c, :e, id, DATE '2031-03-03', DATE '2031-03-03', 1 FROM hrm.leave_types
                        WHERE company_id = :c AND code = 'SICK' RETURNING id
                        """).param("c", companyId).param("e", requesterEmployee).query(Long.class).single();
    }

    private static String code() {
        return "AP" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
    }
}
