package vn.sspack.hrm.platform.application.approval;

import java.time.OffsetDateTime;
import java.util.List;

import vn.sspack.hrm.platform.domain.approval.ApproverType;

/** Kết quả đọc và lệnh ghi của màn cấu hình luồng phê duyệt (PLT-06). Không lộ entity ra ngoài application. */
public final class ApprovalWorkflowViews {

    private ApprovalWorkflowViews() {
    }

    public record StepView(int stepOrder, ApproverType approverType, Long roleId, String roleName, Long userId,
                           String userEmail) {
    }

    /** Loại đơn chưa cấu hình: {@code configured} false, không có cấp, {@code version} null. */
    public record WorkflowView(ApprovalRequestType requestType, boolean configured, String name, boolean active,
                               List<StepView> steps, Integer version, OffsetDateTime updatedAt) {
    }

    public record StepCommand(int stepOrder, ApproverType approverType, Long roleId, Long userId) {
    }

    /** {@code version} null khi cấu hình loại đơn lần đầu. */
    public record SaveWorkflowCommand(String name, boolean active, List<StepCommand> steps, Integer version) {
    }

    public record RoleOption(Long id, String code, String name) {
    }

    public record UserOption(Long id, String email) {
    }

    public record ApproverOptions(List<RoleOption> roles, List<UserOption> users) {
    }
}
