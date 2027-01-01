package vn.sspack.hrm.platform.application.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.OffsetDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import vn.sspack.hrm.platform.application.approval.ApprovalGateway.Decision;
import vn.sspack.hrm.platform.application.approval.ApprovalGateway.PendingApproval;
import vn.sspack.hrm.platform.application.approval.ApprovalGateway.StepProgress;

/** Ràng buộc của các kiểu dữ liệu mà module có đơn cần duyệt dựa vào. */
class ApprovalContractTest {

    @Test
    void rejectionNeedsReason() {
        assertThatIllegalArgumentException().isThrownBy(
                () -> new ApprovalCompleted(1, ApprovalRequestType.LEAVE, 2, 3, false, 4, " "));
        assertThat(new ApprovalCompleted(1, ApprovalRequestType.LEAVE, 2, 3, true, 4, null).approved()).isTrue();
    }

    @Test
    void stepNeedsApproversAndKeepsItsOwnCopy() {
        assertThatIllegalArgumentException().isThrownBy(
                () -> new ApprovalStepStarted(1, ApprovalRequestType.LEAVE, 2, 3, 1, Set.of()));

        Set<Long> approvers = new HashSet<>(Set.of(7L));
        ApprovalStepStarted event = new ApprovalStepStarted(1, ApprovalRequestType.LEAVE, 2, 3, 1, approvers);
        approvers.add(8L);
        assertThat(event.approverUserIds()).containsExactly(7L);
    }

    @Test
    void undecidedStepHasNoDecision() {
        StepProgress waiting = new StepProgress(2, List.of(7L), null, null, null, null);
        PendingApproval pending = new PendingApproval(9, ApprovalRequestType.LEAVE, 2, 3, waiting.step(), 2,
                OffsetDateTime.parse("2027-01-01T08:00:00+07:00"));

        assertThat(waiting.decision()).isNotIn((Object[]) Decision.values());
        assertThat(pending.currentStep()).isEqualTo(pending.totalSteps());
    }
}
