package vn.sspack.hrm.employee.api;

import java.util.List;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import vn.sspack.hrm.employee.api.ContractDtos.ActivateContractRequest;
import vn.sspack.hrm.employee.api.ContractDtos.ContractResponse;
import vn.sspack.hrm.employee.api.ContractDtos.CreateContractRequest;
import vn.sspack.hrm.employee.api.ContractDtos.ExpiringContractResponse;
import vn.sspack.hrm.employee.api.ContractDtos.TerminateContractRequest;
import vn.sspack.hrm.employee.api.ContractDtos.UpdateContractRequest;
import vn.sspack.hrm.employee.application.ContractService;
import vn.sspack.hrm.employee.domain.Contract;
import vn.sspack.hrm.shared.api.PageResponse;
import vn.sspack.hrm.shared.api.RequestActor;

/**
 * EMP-02: hợp đồng lao động. Ghi cần {@code employee:manage} và nhân viên trong phạm vi dữ liệu. Xem: như trên,
 * hoặc chính nhân viên. Không có xóa (SRS mục 6: không xóa cứng hợp đồng).
 */
@Tag(name = "Hợp đồng", description = "EMP-02: hợp đồng lao động")
@RestController
@RequestMapping("/api/v1")
public class ContractController {

    private final ContractService service;
    private final ContractApiMapper mapper;

    public ContractController(ContractService service, ContractApiMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    @Operation(summary = "Hợp đồng của nhân viên",
            description = "Mới nhất trước. 404 nếu nhân viên ngoài phạm vi dữ liệu; 403 nếu thấy hồ sơ nhưng không "
                    + "phải nhân sự hay chính chủ. Nhân viên không thấy bản nháp của mình.")
    @PreAuthorize("hasAuthority('employee:read')")
    @GetMapping("/employees/{employeeId}/contracts")
    public List<ContractResponse> list(@AuthenticationPrincipal Jwt jwt, Authentication auth,
                                       @PathVariable long employeeId) {
        return service.list(EmployeeController.viewer(jwt, auth), employeeId).stream()
                .map(mapper::toResponse).toList();
    }

    @Operation(summary = "Lập hợp đồng nháp")
    @PreAuthorize("hasAuthority('employee:manage')")
    @PostMapping("/employees/{employeeId}/contracts")
    public ResponseEntity<ContractResponse> create(@AuthenticationPrincipal Jwt jwt, HttpServletRequest http,
                                                   @PathVariable long employeeId,
                                                   @Valid @RequestBody CreateContractRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(mapper.toResponse(
                service.create(RequestActor.of(jwt, http), employeeId, mapper.toTerms(request))));
    }

    @Operation(summary = "Hợp đồng sắp hết hạn",
            description = "Hợp đồng đang hiệu lực có ngày kết thúc từ hôm nay đến hôm nay + days, gần nhất trước.")
    @PreAuthorize("hasAuthority('employee:manage')")
    @GetMapping("/contracts/expiring")
    public PageResponse<ExpiringContractResponse> expiring(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "" + Contract.EXPIRY_WARNING_DAYS) int days,
            @Parameter(hidden = true) @PageableDefault(size = 20) Pageable pageable) {
        // Thứ tự cố định theo ngày kết thúc: không nhận sort tùy ý từ client
        Pageable unsorted = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
        return PageResponse.of(service.expiring(RequestActor.companyId(jwt), Long.parseLong(jwt.getSubject()), days,
                unsorted), mapper::toResponse);
    }

    @Operation(summary = "Sửa hợp đồng nháp", description = "409 nếu hợp đồng không còn là nháp.")
    @PreAuthorize("hasAuthority('employee:manage')")
    @PutMapping("/contracts/{id}")
    public ContractResponse update(@AuthenticationPrincipal Jwt jwt, HttpServletRequest http, @PathVariable long id,
                                   @Valid @RequestBody UpdateContractRequest request) {
        return mapper.toResponse(service.update(RequestActor.of(jwt, http), id, request.version(),
                mapper.toTerms(request)));
    }

    @Operation(summary = "Kích hoạt hợp đồng nháp",
            description = "409 nếu nhân viên đã có hợp đồng hiệu lực chồng thời gian.")
    @PreAuthorize("hasAuthority('employee:manage')")
    @PostMapping("/contracts/{id}/activate")
    public ContractResponse activate(@AuthenticationPrincipal Jwt jwt, HttpServletRequest http,
                                     @PathVariable long id, @Valid @RequestBody ActivateContractRequest request) {
        return mapper.toResponse(service.activate(RequestActor.of(jwt, http), id, request.version()));
    }

    @Operation(summary = "Chấm dứt hợp đồng đang hiệu lực")
    @PreAuthorize("hasAuthority('employee:manage')")
    @PostMapping("/contracts/{id}/terminate")
    public ContractResponse terminate(@AuthenticationPrincipal Jwt jwt, HttpServletRequest http,
                                      @PathVariable long id, @Valid @RequestBody TerminateContractRequest request) {
        return mapper.toResponse(service.terminate(RequestActor.of(jwt, http), id, request.version(),
                request.terminatedOn()));
    }
}
