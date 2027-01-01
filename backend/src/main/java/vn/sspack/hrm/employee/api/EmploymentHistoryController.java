package vn.sspack.hrm.employee.api;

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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import vn.sspack.hrm.employee.api.EmploymentHistoryDtos.EmploymentHistoryResponse;
import vn.sspack.hrm.employee.api.EmploymentHistoryDtos.RecordEmploymentEventRequest;
import vn.sspack.hrm.employee.api.EmploymentHistoryDtos.RecordEmploymentEventResponse;
import vn.sspack.hrm.employee.application.EmploymentHistoryService;
import vn.sspack.hrm.shared.api.RequestActor;

/** EMP-03: quá trình công tác. Chỉ xem và thêm; không có sửa, xóa. */
@Tag(name = "Quá trình công tác", description = "EMP-03: điều chuyển, bổ nhiệm, điều chỉnh lương")
@RestController
@RequestMapping("/api/v1/employees/{employeeId}/employment-histories")
public class EmploymentHistoryController {

    private final EmploymentHistoryService service;
    private final EmploymentHistoryApiMapper mapper;

    public EmploymentHistoryController(EmploymentHistoryService service, EmploymentHistoryApiMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    @Operation(summary = "Quá trình công tác của nhân viên",
            description = "Mới nhất trước. 404 nếu nhân viên ngoài phạm vi dữ liệu. Dòng điều chỉnh lương chỉ trả "
                    + "cho nhân sự và chính nhân viên.")
    @PreAuthorize("hasAuthority('employee:read')")
    @GetMapping
    public List<EmploymentHistoryResponse> list(@AuthenticationPrincipal Jwt jwt, Authentication auth,
                                                @PathVariable long employeeId) {
        return service.list(EmployeeController.viewer(jwt, auth), employeeId).stream()
                .map(mapper::toResponse).toList();
    }

    @Operation(summary = "Ghi nhận sự kiện",
            description = "Ngày hiệu lực từ ngày vào làm đến hôm nay. Cập nhật luôn phòng ban, chức danh hiện tại "
                    + "của hồ sơ, trừ khi đã có sự kiện hiệu lực muộn hơn. Điều chỉnh lương chỉ ghi sự kiện; mức "
                    + "lương mới lập ở hợp đồng.")
    @PreAuthorize("hasAuthority('employee:manage')")
    @PostMapping
    public ResponseEntity<RecordEmploymentEventResponse> record(
            @AuthenticationPrincipal Jwt jwt, HttpServletRequest http, @PathVariable long employeeId,
            @Valid @RequestBody RecordEmploymentEventRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(mapper.toResponse(service.record(
                RequestActor.of(jwt, http), employeeId, request.version(), mapper.toEvent(request))));
    }
}
