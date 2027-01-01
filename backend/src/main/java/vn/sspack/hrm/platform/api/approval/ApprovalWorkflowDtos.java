package vn.sspack.hrm.platform.api.approval;

import java.time.OffsetDateTime;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import vn.sspack.hrm.platform.application.approval.ApprovalRequestType;
import vn.sspack.hrm.platform.domain.approval.ApproverType;

/** DTO của API cấu hình luồng phê duyệt (PLT-06). */
public final class ApprovalWorkflowDtos {

    private ApprovalWorkflowDtos() {
    }

    public record StepResponse(int stepOrder, ApproverType approverType, Long roleId, String roleName, Long userId,
                               String userEmail) {
    }

    @Schema(description = "Luồng phê duyệt của một loại đơn")
    public record WorkflowResponse(ApprovalRequestType requestType,
                                   @Schema(description = "false: loại đơn chưa từng được cấu hình") boolean configured,
                                   String name, boolean active, List<StepResponse> steps,
                                   @Schema(description = "Gửi lại khi sửa để phát hiện sửa trùng; null nếu chưa cấu hình")
                                   Integer version,
                                   OffsetDateTime updatedAt) {
    }

    @Schema(description = "Một cấp duyệt; roleId bắt buộc với ROLE, userId bắt buộc với USER")
    public record StepRequest(
            @NotNull(message = "Thiếu số thứ tự cấp") Integer stepOrder,
            @NotNull(message = "Vui lòng chọn người duyệt") ApproverType approverType,
            Long roleId,
            Long userId) {
    }

    @Schema(description = "Thay toàn bộ cấu hình của loại đơn")
    public record SaveWorkflowRequest(
            @NotBlank(message = "Vui lòng nhập tên luồng")
            @Size(max = 150, message = "Tên luồng tối đa 150 ký tự") String name,

            @NotNull(message = "Vui lòng chọn bật hoặc tắt luồng") Boolean active,

            @NotEmpty(message = "Luồng phê duyệt phải có ít nhất một cấp")
            @Size(max = 3, message = "Luồng phê duyệt tối đa 3 cấp")
            List<@NotNull(message = "Cấp duyệt không được rỗng") @Valid StepRequest> steps,

            @Schema(description = "Bỏ trống khi cấu hình lần đầu") Integer version) {
    }

    public record RoleOptionResponse(Long id, String code, String name) {
    }

    public record UserOptionResponse(Long id, String email) {
    }

    @Schema(description = "Vai trò và tài khoản chọn được làm người duyệt")
    public record ApproverOptionsResponse(List<RoleOptionResponse> roles, List<UserOptionResponse> users) {
    }
}
