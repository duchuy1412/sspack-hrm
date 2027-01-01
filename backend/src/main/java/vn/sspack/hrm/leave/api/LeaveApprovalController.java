package vn.sspack.hrm.leave.api;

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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import vn.sspack.hrm.leave.api.LeaveRequestDtos.ApproveBatchRequest;
import vn.sspack.hrm.leave.api.LeaveRequestDtos.ApproveLeaveRequest;
import vn.sspack.hrm.leave.api.LeaveRequestDtos.BatchResultResponse;
import vn.sspack.hrm.leave.api.LeaveRequestDtos.LeaveRequestDetailResponse;
import vn.sspack.hrm.leave.api.LeaveRequestDtos.PendingLeaveResponse;
import vn.sspack.hrm.leave.api.LeaveRequestDtos.RejectLeaveRequest;
import vn.sspack.hrm.leave.application.LeaveApprovalService;
import vn.sspack.hrm.platform.application.approval.ApprovalGateway.Decision;
import vn.sspack.hrm.shared.api.RequestActor;

/** LEV-03: cần {@code leave:approve} VÀ là người duyệt của cấp hiện tại (kiểm ở bộ máy phê duyệt). */
@Tag(name = "Nghỉ phép", description = "LEV-03: duyệt đơn nghỉ")
@RestController
@RequestMapping("/api/v1/leave-requests")
@PreAuthorize("hasAuthority('leave:approve')")
public class LeaveApprovalController {

    private final LeaveApprovalService service;
    private final LeaveRequestApiMapper mapper;

    public LeaveApprovalController(LeaveApprovalService service, LeaveRequestApiMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    @Operation(summary = "Đơn đang chờ tôi duyệt", description = "Cũ nhất trước.")
    @GetMapping("/pending-approvals")
    public List<PendingLeaveResponse> pending(@AuthenticationPrincipal Jwt jwt) {
        return service.pending(RequestActor.companyId(jwt), Long.parseLong(jwt.getSubject())).stream()
                .map(mapper::toResponse).toList();
    }

    @Operation(summary = "Duyệt đơn",
            description = "409 APPROVAL_STEP_CHANGED khi đơn đã sang cấp khác, APPROVAL_ALREADY_DECIDED khi đã xong.")
    @PostMapping("/{id}/approve")
    public LeaveRequestDetailResponse approve(@AuthenticationPrincipal Jwt jwt, HttpServletRequest http,
                                              @PathVariable long id, @Valid @RequestBody ApproveLeaveRequest request) {
        return mapper.toResponse(service.decide(RequestActor.of(jwt, http), id, request.step(), Decision.APPROVE,
                request.comment()));
    }

    @Operation(summary = "Từ chối đơn", description = "Bắt buộc có lý do; phép đang giữ được trả ngay.")
    @PostMapping("/{id}/reject")
    public LeaveRequestDetailResponse reject(@AuthenticationPrincipal Jwt jwt, HttpServletRequest http,
                                             @PathVariable long id, @Valid @RequestBody RejectLeaveRequest request) {
        return mapper.toResponse(service.decide(RequestActor.of(jwt, http), id, request.step(), Decision.REJECT,
                request.reason()));
    }

    @Operation(summary = "Duyệt nhiều đơn",
            description = "Mỗi đơn một transaction riêng; luôn trả 200 kèm kết quả từng đơn.")
    @PostMapping("/approve-batch")
    public BatchResultResponse approveBatch(@AuthenticationPrincipal Jwt jwt, HttpServletRequest http,
                                            @Valid @RequestBody ApproveBatchRequest request) {
        return new BatchResultResponse(service.approveBatch(RequestActor.of(jwt, http),
                request.items().stream().map(mapper::toCommand).toList()).stream().map(mapper::toResponse).toList());
    }
}
