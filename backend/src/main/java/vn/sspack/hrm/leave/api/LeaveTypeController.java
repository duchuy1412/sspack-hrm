package vn.sspack.hrm.leave.api;

import java.util.List;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import vn.sspack.hrm.leave.api.LeaveDtos.CreateLeaveTypeRequest;
import vn.sspack.hrm.leave.api.LeaveDtos.LeaveTypeResponse;
import vn.sspack.hrm.leave.api.LeaveDtos.LeaveTypeStatusRequest;
import vn.sspack.hrm.leave.api.LeaveDtos.UpdateLeaveTypeRequest;
import vn.sspack.hrm.leave.application.LeaveTypeService;
import vn.sspack.hrm.shared.api.RequestActor;

/** LEV-01: loại nghỉ. Ai dùng phân hệ nghỉ phép cũng đọc được loại đang bật; ghi cần {@code leave:configure}. */
@Tag(name = "Nghỉ phép", description = "LEV-01: loại nghỉ")
@RestController
@RequestMapping("/api/v1/leave-types")
public class LeaveTypeController {

    private final LeaveTypeService service;
    private final LeaveApiMapper mapper;

    public LeaveTypeController(LeaveTypeService service, LeaveApiMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    @Operation(summary = "Danh sách loại nghỉ",
            description = "includeInactive chỉ có tác dụng với người có leave:configure.")
    @PreAuthorize("hasAnyAuthority('leave:read', 'leave:request', 'leave:configure')")
    @GetMapping
    public List<LeaveTypeResponse> list(@AuthenticationPrincipal Jwt jwt, Authentication auth,
                                        @RequestParam(defaultValue = "false") boolean includeInactive) {
        boolean canConfigure = auth.getAuthorities().stream()
                .anyMatch(a -> "leave:configure".equals(a.getAuthority()));
        return service.list(RequestActor.companyId(jwt), includeInactive && canConfigure).stream()
                .map(mapper::toResponse).toList();
    }

    @Operation(summary = "Tạo loại nghỉ")
    @PreAuthorize("hasAuthority('leave:configure')")
    @PostMapping
    public ResponseEntity<LeaveTypeResponse> create(@AuthenticationPrincipal Jwt jwt, HttpServletRequest http,
                                                    @Valid @RequestBody CreateLeaveTypeRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(mapper.toResponse(service.create(RequestActor.of(jwt, http), mapper.toCommand(request))));
    }

    @Operation(summary = "Sửa loại nghỉ", description = "Loại đã có đơn không đổi được cờ trừ quỹ và có lương.")
    @PreAuthorize("hasAuthority('leave:configure')")
    @PutMapping("/{id}")
    public LeaveTypeResponse update(@AuthenticationPrincipal Jwt jwt, HttpServletRequest http, @PathVariable long id,
                                    @Valid @RequestBody UpdateLeaveTypeRequest request) {
        return mapper.toResponse(service.update(RequestActor.of(jwt, http), id, mapper.toCommand(request)));
    }

    @Operation(summary = "Bật hoặc tắt loại nghỉ")
    @PreAuthorize("hasAuthority('leave:configure')")
    @PutMapping("/{id}/status")
    public LeaveTypeResponse changeStatus(@AuthenticationPrincipal Jwt jwt, HttpServletRequest http,
                                          @PathVariable long id, @Valid @RequestBody LeaveTypeStatusRequest request) {
        return mapper.toResponse(service.changeStatus(RequestActor.of(jwt, http), id, mapper.toCommand(request)));
    }
}
