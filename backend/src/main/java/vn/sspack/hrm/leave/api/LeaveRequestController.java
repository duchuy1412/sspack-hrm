package vn.sspack.hrm.leave.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import vn.sspack.hrm.leave.api.LeaveRequestDtos.LeavePreviewResponse;
import vn.sspack.hrm.leave.api.LeaveRequestDtos.LeaveRequestDetailResponse;
import vn.sspack.hrm.leave.api.LeaveRequestDtos.LeaveRequestResponse;
import vn.sspack.hrm.leave.api.LeaveRequestDtos.PreviewLeaveRequest;
import vn.sspack.hrm.leave.api.LeaveRequestDtos.SubmitLeaveRequest;
import vn.sspack.hrm.leave.application.LeaveRequestService;
import vn.sspack.hrm.leave.application.LeaveRequestService.SubmitCommand;
import vn.sspack.hrm.leave.domain.LeaveRequestStatus;
import vn.sspack.hrm.shared.api.PageResponse;
import vn.sspack.hrm.shared.api.RequestActor;

/** LEV-02: nhân viên gửi, theo dõi, rút đơn nghỉ; người có {@code leave:read} xem đơn trong phạm vi. */
@Tag(name = "Nghỉ phép", description = "LEV-02: đơn nghỉ")
@RestController
@RequestMapping("/api/v1/leave-requests")
public class LeaveRequestController {

    private final LeaveRequestService service;
    private final LeaveRequestApiMapper mapper;

    public LeaveRequestController(LeaveRequestService service, LeaveRequestApiMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    @Operation(summary = "Xem trước số ngày nghỉ", description = "Không ghi dữ liệu.")
    @PreAuthorize("hasAuthority('leave:request')")
    @PostMapping("/preview")
    public LeavePreviewResponse preview(@AuthenticationPrincipal Jwt jwt,
                                        @Valid @RequestBody PreviewLeaveRequest request) {
        return mapper.toResponse(service.preview(RequestActor.companyId(jwt), userId(jwt), request.leaveTypeId(),
                mapper.toPeriod(request)));
    }

    @Operation(summary = "Gửi đơn nghỉ", description = "Giữ phép ngay và đưa vào luồng duyệt.")
    @PreAuthorize("hasAuthority('leave:request')")
    @PostMapping
    public ResponseEntity<LeaveRequestResponse> submit(@AuthenticationPrincipal Jwt jwt, HttpServletRequest http,
                                                       @Valid @RequestBody SubmitLeaveRequest request) {
        SubmitCommand command = new SubmitCommand(request.leaveTypeId(), mapper.toPeriod(request), request.reason());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(mapper.toResponse(service.submit(RequestActor.of(jwt, http), command)));
    }

    @Operation(summary = "Đơn nghỉ của tôi", description = "Ngày nghỉ mới nhất trước.")
    @PreAuthorize("hasAuthority('leave:request')")
    @GetMapping("/me")
    public PageResponse<LeaveRequestResponse> mine(@AuthenticationPrincipal Jwt jwt,
                                                   @Parameter(hidden = true) @PageableDefault(size = 20)
                                                   Pageable pageable) {
        return PageResponse.of(service.mine(RequestActor.companyId(jwt), userId(jwt), pageable),
                mapper::toResponse);
    }

    @Operation(summary = "Đơn nghỉ trong phạm vi dữ liệu", description = "Không kèm lý do nghỉ của người khác.")
    @PreAuthorize("hasAuthority('leave:read')")
    @GetMapping
    public PageResponse<LeaveRequestResponse> list(@AuthenticationPrincipal Jwt jwt,
                                                   @RequestParam(required = false) LeaveRequestStatus status,
                                                   @Parameter(hidden = true) @PageableDefault(size = 20)
                                                   Pageable pageable) {
        return PageResponse.of(service.list(RequestActor.companyId(jwt), userId(jwt), status, pageable),
                mapper::toResponse);
    }

    @Operation(summary = "Chi tiết và tiến trình duyệt",
            description = "Chủ đơn, người duyệt của đơn, hoặc người có leave:read trong phạm vi; ngoài ra 404.")
    @PreAuthorize("hasAnyAuthority('leave:read', 'leave:request', 'leave:approve')")
    @GetMapping("/{id}")
    public LeaveRequestDetailResponse detail(@AuthenticationPrincipal Jwt jwt, Authentication auth,
                                             @PathVariable long id) {
        boolean canRead = auth.getAuthorities().stream().anyMatch(a -> "leave:read".equals(a.getAuthority()));
        return mapper.toResponse(service.detail(RequestActor.companyId(jwt), userId(jwt), canRead, id));
    }

    @Operation(summary = "Rút đơn đang chờ duyệt", description = "Phép đang giữ được trả ngay.")
    @PreAuthorize("hasAuthority('leave:request')")
    @PostMapping("/{id}/cancel")
    public LeaveRequestResponse cancel(@AuthenticationPrincipal Jwt jwt, HttpServletRequest http,
                                       @PathVariable long id) {
        return mapper.toResponse(service.cancel(RequestActor.of(jwt, http), id));
    }

    private static long userId(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
