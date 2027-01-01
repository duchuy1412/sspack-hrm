package vn.sspack.hrm.platform.domain.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import vn.sspack.hrm.platform.application.approval.ApprovalRequestType;
import vn.sspack.hrm.shared.error.ApiException;

/** PLT-06: quy tắc cấu hình 1–3 cấp. */
class ApprovalWorkflowTest {

    static final OffsetDateTime NOW = OffsetDateTime.parse("2027-01-01T08:00:00+07:00");
    static final ApprovalStep HEAD = new ApprovalStep(ApproverType.DEPARTMENT_HEAD, null, null);
    static final ApprovalStep HR = new ApprovalStep(ApproverType.ROLE, 2L, null);
    static final ApprovalStep PERSON = new ApprovalStep(ApproverType.USER, null, 7L);

    @Test
    void keepsStepsInOrderAndTrimsName() {
        ApprovalWorkflow workflow = create("  Duyệt nghỉ ", Map.of(3, PERSON, 1, HEAD, 2, HR));

        assertThat(workflow.getName()).isEqualTo("Duyệt nghỉ");
        assertThat(workflow.orderedSteps()).containsExactly(HEAD, HR, PERSON);
    }

    @Test
    @DisplayName("Sửa thay toàn bộ các cấp, bớt cấp được")
    void configureReplacesSteps() {
        ApprovalWorkflow workflow = create("Duyệt nghỉ", Map.of(1, HEAD, 2, HR, 3, PERSON));

        workflow.configure("Chỉ HR", false, Map.of(1, HR), NOW.plusDays(1));

        assertThat(workflow.orderedSteps()).containsExactly(HR);
        assertThat(workflow.isActive()).isFalse();
        assertThat(workflow.getUpdatedAt()).isEqualTo(NOW.plusDays(1));
    }

    @Test
    void rejectsWrongStepCount() {
        assertCode("APPROVAL_STEP_COUNT_INVALID", Map.of());
        assertCode("APPROVAL_STEP_COUNT_INVALID", Map.of(1, HEAD, 2, HEAD, 3, HEAD, 4, HR));
    }

    @Test
    void rejectsGapsInOrder() {
        assertCode("APPROVAL_STEP_ORDER_INVALID", Map.of(1, HEAD, 3, HR));
        assertCode("APPROVAL_STEP_ORDER_INVALID", Map.of(0, HEAD, 1, HR));
        assertCode("APPROVAL_STEP_ORDER_INVALID", Map.of(2, HEAD));
    }

    @Test
    void roleAndUserStepsNeedTheirTarget() {
        assertCode("APPROVAL_STEP_ROLE_REQUIRED", Map.of(1, new ApprovalStep(ApproverType.ROLE, null, 7L)));
        assertCode("APPROVAL_STEP_USER_REQUIRED", Map.of(1, new ApprovalStep(ApproverType.USER, 2L, null)));
    }

    @Test
    void rejectsBlankOrLongName() {
        for (String name : new String[] {null, "  ", "x".repeat(151)}) {
            assertThatThrownBy(() -> create(name, Map.of(1, HEAD)))
                    .isInstanceOfSatisfying(ApiException.class,
                            e -> assertThat(e.code()).isEqualTo("APPROVAL_NAME_INVALID"));
        }
    }

    @Test
    void stepDropsTargetOfOtherTypes() {
        assertThat(new ApprovalStep(ApproverType.DEPARTMENT_HEAD, 2L, 7L)).isEqualTo(HEAD);
    }

    private static void assertCode(String code, Map<Integer, ApprovalStep> steps) {
        assertThatThrownBy(() -> create("Duyệt nghỉ", steps))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    private static ApprovalWorkflow create(String name, Map<Integer, ApprovalStep> steps) {
        return ApprovalWorkflow.create(1L, ApprovalRequestType.LEAVE, name, true, steps, NOW);
    }
}
