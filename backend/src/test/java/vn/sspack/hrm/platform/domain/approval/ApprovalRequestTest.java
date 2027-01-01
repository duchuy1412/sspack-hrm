package vn.sspack.hrm.platform.domain.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import vn.sspack.hrm.platform.application.approval.ApprovalGateway.Decision;
import vn.sspack.hrm.platform.application.approval.ApprovalRequestType;
import vn.sspack.hrm.shared.error.ApiException;

/** PLT-06: quy tắc chuyển cấp của một phiếu duyệt. */
class ApprovalRequestTest {

    static final OffsetDateTime NOW = OffsetDateTime.parse("2027-01-01T08:00:00+07:00");
    static final long REQUESTER = 100;

    /** Ba cấp chỉ định tài khoản 1, 2, 3; test điều khiển ai duyệt được từng cấp qua {@link #staff}. */
    final Map<Long, Set<Long>> staff = new HashMap<>(Map.of(1L, Set.of(11L), 2L, Set.of(21L, 22L), 3L, Set.of(31L)));
    final StepApprovers resolver = step -> staff.get(step.userId());

    @Test
    @DisplayName("Duyệt lần lượt từng cấp, cấp cuối duyệt xong thì đơn được duyệt")
    void walksThroughEveryStep() {
        ApprovalRequest request = submit(3);
        assertThat(request.getCurrentStep()).isEqualTo(1);
        assertThat(request.approversOf(1)).containsExactly(11L);
        assertThat(request.approversOf(2)).as("chốt khi cấp bắt đầu, không phải lúc gửi").isEmpty();

        approve(request, 11);
        assertThat(request.getCurrentStep()).isEqualTo(2);
        assertThat(request.approversOf(2)).containsExactly(21L, 22L);

        approve(request, 22);
        approve(request, 31);
        assertThat(request.getStatus()).isEqualTo(ApprovalStatus.APPROVED);
        assertThat(request.getCompletedAt()).isEqualTo(NOW);
        assertThat(request.actionOf(2)).hasValueSatisfying(a -> assertThat(a.approverId()).isEqualTo(22L));
    }

    @Test
    @DisplayName("Người duyệt chốt khi cấp bắt đầu: đổi nhân sự trước đó có tác dụng, sau đó thì không")
    void approversAreFrozenWhenStepStarts() {
        ApprovalRequest request = submit(2);
        staff.put(1L, Set.of(12L));
        staff.put(2L, Set.of(23L));

        assertCode("APPROVAL_NOT_APPROVER", () -> approve(request, 12));
        approve(request, 11);
        assertThat(request.approversOf(2)).containsExactly(23L);
    }

    @Test
    @DisplayName("Cấp đầu rỗng: bắt đầu ở cấp sau")
    void skipsEmptyFirstStep() {
        staff.put(1L, Set.of());

        ApprovalRequest request = submit(3);

        assertThat(request.getCurrentStep()).isEqualTo(2);
        assertThat(request.relevantSteps()).containsExactly(2, 3);
    }

    @Test
    @DisplayName("Cấp giữa rỗng: duyệt cấp 1 xong sang thẳng cấp 3")
    void skipsEmptyMiddleStep() {
        staff.put(2L, Set.of());
        ApprovalRequest request = submit(3);

        approve(request, 11);

        assertThat(request.getCurrentStep()).isEqualTo(3);
        assertThat(request.relevantSteps()).containsExactly(1, 3);
    }

    @Test
    @DisplayName("Mọi cấp còn lại rỗng sau khi đã có cấp duyệt: đơn được duyệt")
    void remainingEmptyStepsCompleteAsApproved() {
        ApprovalRequest request = submit(3);
        staff.put(2L, Set.of());
        staff.put(3L, Set.of());

        approve(request, 11);

        assertThat(request.getStatus()).isEqualTo(ApprovalStatus.APPROVED);
        assertThat(request.getCurrentStep()).isEqualTo(1);
        assertThat(request.relevantSteps()).containsExactly(1);
    }

    @Test
    void cannotSubmitWithoutAnyApprover() {
        staff.replaceAll((step, users) -> Set.of());

        assertCode("APPROVAL_NO_APPROVER", () -> submit(3));
    }

    @Test
    @DisplayName("Người gửi không duyệt đơn của mình; cấp chỉ có người gửi coi như rỗng")
    void requesterNeverApproves() {
        staff.put(1L, Set.of(REQUESTER));
        staff.put(2L, Set.of(REQUESTER, 21L));

        ApprovalRequest request = submit(2);

        assertThat(request.getCurrentStep()).isEqualTo(2);
        assertThat(request.approversOf(2)).containsExactly(21L);
        assertCode("APPROVAL_NOT_APPROVER", () -> approve(request, REQUESTER));
    }

    @Test
    @DisplayName("Từ chối kết thúc đơn, bắt buộc có lý do, các cấp sau không còn trong tiến trình")
    void rejectionEndsRequest() {
        ApprovalRequest request = submit(3);

        assertCode("APPROVAL_COMMENT_REQUIRED", () -> decide(request, 11, Decision.REJECT, "  "));
        assertThat(request.isPending()).isTrue();

        decide(request, 11, Decision.REJECT, "  Thiếu người trực ca ");
        assertThat(request.getStatus()).isEqualTo(ApprovalStatus.REJECTED);
        assertThat(request.actionOf(1)).hasValueSatisfying(
                a -> assertThat(a.comment()).isEqualTo("Thiếu người trực ca"));
        assertThat(request.relevantSteps()).containsExactly(1);
        assertCode("APPROVAL_ALREADY_DECIDED", () -> approve(request, 11));
    }

    @Test
    @DisplayName("Bấm đúp: người có mặt ở cả hai cấp không duyệt luôn cấp sau")
    void doubleClickDoesNotApproveNextStep() {
        ApprovalRequest request = ApprovalRequest.submit(workflow(2), 5, REQUESTER, step -> Set.of(11L), NOW);

        request.decide(11, 1, Decision.APPROVE, null, step -> Set.of(11L), NOW);
        assertCode("APPROVAL_STEP_CHANGED",
                () -> request.decide(11, 1, Decision.APPROVE, null, step -> Set.of(11L), NOW));

        assertThat(request.isPending()).isTrue();
        assertThat(request.getCurrentStep()).isEqualTo(2);
        assertThat(request.actionOf(2)).isEmpty();
    }

    @Test
    void commentHasMaximumLength() {
        ApprovalRequest request = submit(1);

        assertCode("APPROVAL_COMMENT_TOO_LONG",
                () -> decide(request, 11, Decision.APPROVE, "x".repeat(ApprovalRequest.COMMENT_MAX + 1)));
    }

    @Test
    void onlyRequesterCancelsWhilePending() {
        ApprovalRequest request = submit(2);

        assertCode("APPROVAL_NOT_REQUESTER", () -> request.cancel(11, NOW));
        request.cancel(REQUESTER, NOW);

        assertThat(request.getStatus()).isEqualTo(ApprovalStatus.CANCELLED);
        assertCode("APPROVAL_ALREADY_DECIDED", () -> request.cancel(REQUESTER, NOW));
        assertCode("APPROVAL_ALREADY_DECIDED", () -> approve(request, 11));
    }

    @Test
    void inactiveWorkflowTakesNoRequest() {
        ApprovalWorkflow workflow = workflow(1);
        workflow.configure("Tắt", false, Map.of(1, step(1)), NOW);

        assertCode("APPROVAL_WORKFLOW_INACTIVE",
                () -> ApprovalRequest.submit(workflow, 5, REQUESTER, resolver, NOW));
    }

    @Test
    @DisplayName("Đổi luồng không ảnh hưởng đơn đã gửi")
    void runningRequestKeepsItsSteps() {
        ApprovalWorkflow workflow = workflow(2);
        ApprovalRequest request = ApprovalRequest.submit(workflow, 5, REQUESTER, resolver, NOW);

        workflow.configure("Một cấp", false, Map.of(1, step(3)), NOW);
        approve(request, 11);

        assertThat(request.totalSteps()).isEqualTo(2);
        assertThat(request.approversOf(2)).containsExactly(21L, 22L);
    }

    // ================================================================= tiện ích

    private ApprovalRequest submit(int steps) {
        return ApprovalRequest.submit(workflow(steps), 5, REQUESTER, resolver, NOW);
    }

    private static ApprovalWorkflow workflow(int count) {
        Map<Integer, ApprovalStep> steps = new HashMap<>();
        for (int i = 1; i <= count; i++) {
            steps.put(i, step(i));
        }
        return ApprovalWorkflow.create(1L, ApprovalRequestType.LEAVE, "Duyệt nghỉ", true, steps, NOW);
    }

    private static ApprovalStep step(long user) {
        return new ApprovalStep(ApproverType.USER, null, user);
    }

    private void approve(ApprovalRequest request, long user) {
        decide(request, user, Decision.APPROVE, null);
    }

    private void decide(ApprovalRequest request, long user, Decision decision, String comment) {
        request.decide(user, request.getCurrentStep(), decision, comment, resolver, NOW);
    }

    private static void assertCode(String code, ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(code));
    }
}
