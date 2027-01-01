package vn.sspack.hrm.leave.api;

import java.util.List;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import vn.sspack.hrm.leave.api.LeaveDtos.CopyHolidaysResponse;
import vn.sspack.hrm.leave.api.LeaveDtos.CreateHolidayRequest;
import vn.sspack.hrm.leave.api.LeaveDtos.HolidayResponse;
import vn.sspack.hrm.leave.api.LeaveDtos.UpdateHolidayRequest;
import vn.sspack.hrm.leave.api.LeaveDtos.YearRequest;
import vn.sspack.hrm.leave.application.HolidayService;
import vn.sspack.hrm.shared.api.RequestActor;

/** LEV-06: ngày lễ theo năm. Ai dùng phân hệ nghỉ phép cũng đọc được; ghi cần {@code leave:configure}. */
@Tag(name = "Nghỉ phép", description = "LEV-06: ngày lễ")
@RestController
@RequestMapping("/api/v1/holidays")
public class HolidayController {

    private final HolidayService service;
    private final LeaveApiMapper mapper;

    public HolidayController(HolidayService service, LeaveApiMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    @Operation(summary = "Ngày lễ của một năm", description = "Bỏ trống year là năm hiện tại.")
    @PreAuthorize("hasAnyAuthority('leave:read', 'leave:request', 'leave:configure')")
    @GetMapping
    public List<HolidayResponse> list(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) Integer year) {
        return service.list(RequestActor.companyId(jwt), year).stream().map(mapper::toResponse).toList();
    }

    @Operation(summary = "Thêm ngày lễ")
    @PreAuthorize("hasAuthority('leave:configure')")
    @PostMapping
    public ResponseEntity<HolidayResponse> create(@AuthenticationPrincipal Jwt jwt, HttpServletRequest http,
                                                  @Valid @RequestBody CreateHolidayRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(mapper.toResponse(service.create(RequestActor.of(jwt, http), mapper.toCommand(request))));
    }

    @Operation(summary = "Sao chép ngày lễ từ năm trước",
            description = "Chỉ sao chép ngày dương lịch cố định. Tết Nguyên đán, Giỗ Tổ (âm lịch) và ngày nghỉ bù "
                    + "phải nhập tay. Chạy lại chỉ thêm ngày còn thiếu.")
    @PreAuthorize("hasAuthority('leave:configure')")
    @PostMapping("/copy")
    public CopyHolidaysResponse copy(@AuthenticationPrincipal Jwt jwt, HttpServletRequest http,
                                     @Valid @RequestBody YearRequest request) {
        return mapper.toResponse(service.copyFromPreviousYear(RequestActor.of(jwt, http), request.year()));
    }

    @Operation(summary = "Sửa ngày lễ")
    @PreAuthorize("hasAuthority('leave:configure')")
    @PutMapping("/{id}")
    public HolidayResponse update(@AuthenticationPrincipal Jwt jwt, HttpServletRequest http, @PathVariable long id,
                                  @Valid @RequestBody UpdateHolidayRequest request) {
        return mapper.toResponse(service.update(RequestActor.of(jwt, http), id, mapper.toCommand(request)));
    }

    @Operation(summary = "Xóa ngày lễ")
    @PreAuthorize("hasAuthority('leave:configure')")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt jwt, HttpServletRequest http,
                                       @PathVariable long id) {
        service.delete(RequestActor.of(jwt, http), id);
        return ResponseEntity.noContent().build();
    }
}
