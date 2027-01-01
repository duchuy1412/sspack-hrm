package vn.sspack.hrm.leave.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import vn.sspack.hrm.leave.api.LeaveDtos.CloseYearResponse;
import vn.sspack.hrm.leave.api.LeaveDtos.EmployeeLeaveBalanceResponse;
import vn.sspack.hrm.leave.api.LeaveDtos.LeaveBalanceResponse;
import vn.sspack.hrm.leave.api.LeaveDtos.YearRequest;
import vn.sspack.hrm.leave.application.LeaveBalanceService;
import vn.sspack.hrm.shared.api.PageResponse;
import vn.sspack.hrm.shared.api.RequestActor;

/** Quỹ phép năm: của bản thân, của nhân viên trong phạm vi dữ liệu, và thao tác chốt quỹ của HR. */
@Tag(name = "Nghỉ phép", description = "Quỹ phép năm")
@RestController
@RequestMapping("/api/v1/leave-balances")
public class LeaveBalanceController {

    private final LeaveBalanceService service;
    private final LeaveApiMapper mapper;

    public LeaveBalanceController(LeaveBalanceService service, LeaveApiMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    @Operation(summary = "Quỹ phép của tôi", description = "Bỏ trống year là năm hiện tại.")
    @PreAuthorize("hasAuthority('leave:request')")
    @GetMapping("/me")
    public LeaveBalanceResponse mine(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) Integer year) {
        return mapper.toResponse(service.mine(RequestActor.companyId(jwt), Long.parseLong(jwt.getSubject()), year));
    }

    @Operation(summary = "Quỹ phép nhân viên",
            description = "Nhân viên đang làm việc trong phạm vi dữ liệu của người xem, xếp theo mã nhân viên.")
    @PreAuthorize("hasAuthority('leave:read')")
    @GetMapping
    public PageResponse<EmployeeLeaveBalanceResponse> list(@AuthenticationPrincipal Jwt jwt,
                                                           @RequestParam(required = false) Integer year,
                                                           @Parameter(hidden = true) @PageableDefault(size = 20)
                                                           Pageable pageable) {
        return PageResponse.of(service.list(RequestActor.companyId(jwt), Long.parseLong(jwt.getSubject()), year,
                pageable), mapper::toResponse);
    }

    @Operation(summary = "Chốt quỹ phép năm",
            description = "Tạo quỹ năm hiện tại cho mọi nhân viên đang làm việc và chuyển phép dư năm trước. "
                    + "Chạy lại không cộng dồn hai lần.")
    @PreAuthorize("hasAuthority('leave:configure')")
    @PostMapping("/close")
    public CloseYearResponse close(@AuthenticationPrincipal Jwt jwt, HttpServletRequest http,
                                   @Valid @RequestBody YearRequest request) {
        return mapper.toResponse(service.closeYear(RequestActor.of(jwt, http), request.year()));
    }
}
