package vn.sspack.hrm.platform.api.approval;

import java.util.List;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import vn.sspack.hrm.platform.api.approval.ApprovalWorkflowDtos.ApproverOptionsResponse;
import vn.sspack.hrm.platform.api.approval.ApprovalWorkflowDtos.SaveWorkflowRequest;
import vn.sspack.hrm.platform.api.approval.ApprovalWorkflowDtos.WorkflowResponse;
import vn.sspack.hrm.platform.application.approval.ApprovalRequestType;
import vn.sspack.hrm.platform.application.approval.ApprovalWorkflowService;
import vn.sspack.hrm.shared.api.RequestActor;

/** PLT-06: cấu hình luồng phê duyệt. Chỉ người có {@code approval:configure} (mặc định là HR). */
@Tag(name = "Luồng phê duyệt", description = "PLT-06: cấu hình 1–3 cấp duyệt cho từng loại đơn")
@RestController
@RequestMapping("/api/v1/approval-workflows")
@PreAuthorize("hasAuthority('approval:configure')")
public class ApprovalWorkflowController {

    private final ApprovalWorkflowService service;
    private final ApprovalWorkflowApiMapper mapper;

    public ApprovalWorkflowController(ApprovalWorkflowService service, ApprovalWorkflowApiMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    @Operation(summary = "Luồng phê duyệt của mọi loại đơn", description = "Gồm cả loại đơn chưa cấu hình.")
    @GetMapping
    public List<WorkflowResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return service.list(RequestActor.companyId(jwt)).stream().map(mapper::toResponse).toList();
    }

    @Operation(summary = "Vai trò và tài khoản chọn được làm người duyệt",
            description = "Chỉ mã và tên hiển thị của vai trò, email của tài khoản đang hoạt động.")
    @GetMapping("/approver-options")
    public ApproverOptionsResponse approverOptions(@AuthenticationPrincipal Jwt jwt) {
        return mapper.toResponse(service.approverOptions(RequestActor.companyId(jwt)));
    }

    @Operation(summary = "Cấu hình luồng của một loại đơn",
            description = "Thay tên, trạng thái bật và toàn bộ các cấp. Đơn đã gửi vẫn theo cấu hình lúc gửi.")
    @PutMapping("/{requestType}")
    public WorkflowResponse save(@AuthenticationPrincipal Jwt jwt, HttpServletRequest http,
                                 @PathVariable ApprovalRequestType requestType,
                                 @Valid @RequestBody SaveWorkflowRequest request) {
        return mapper.toResponse(service.save(RequestActor.of(jwt, http), requestType, mapper.toCommand(request)));
    }
}
