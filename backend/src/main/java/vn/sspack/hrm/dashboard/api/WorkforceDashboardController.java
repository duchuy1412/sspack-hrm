package vn.sspack.hrm.dashboard.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import vn.sspack.hrm.dashboard.application.WorkforceDashboardService;
import vn.sspack.hrm.dashboard.application.WorkforceDashboardService.WorkforceStructure;
import vn.sspack.hrm.dashboard.application.WorkforceDashboardService.WorkforceTrend;
import vn.sspack.hrm.employee.application.WorkforceStatsService.GroupCount;
import vn.sspack.hrm.shared.api.RequestActor;

/** DSH-01, DSH-02: số liệu nhân sự gộp trong phạm vi dữ liệu của người xem. */
@Tag(name = "Dashboard nhân sự", description = "DSH-01, DSH-02: chỉ số và cơ cấu nhân sự")
@RestController
@RequestMapping("/api/v1/dashboard")
@PreAuthorize("hasAuthority('dashboard:read')")
public class WorkforceDashboardController {

    public record TrendMonthResponse(
            @Schema(example = "2026-11") String month,
            @Schema(description = "Ngày chốt số: cuối tháng, tháng hiện tại là hôm nay") LocalDate asOf,
            @Schema(description = "Đã vào làm và chưa nghỉ tính đến ngày chốt; ngày nghỉ không còn được tính")
            long headcount,
            long hires,
            long leavers,
            @Schema(description = "Số nghỉ / trung bình đầu kỳ và cuối kỳ × 100; null khi mẫu số bằng 0",
                    example = "3.8", nullable = true) BigDecimal turnoverRate) {
    }

    public record WorkforceTrendResponse(
            @Schema(description = "Theo thứ tự thời gian, cuối cùng là tháng hiện tại") List<TrendMonthResponse> months,
            @Schema(description = "Hồ sơ đã nghỉ nhưng ngày nghỉ thiếu hoặc không hợp lệ, không có trong số liệu")
            long unresolvedLeavers) {
    }

    public record DepartmentCountResponse(long departmentId, String name, long employees) {
    }

    public record GroupCountResponse(
            @Schema(description = "Mã nhóm; UNKNOWN là chưa có thông tin", example = "FROM_25_TO_34") String key,
            long employees) {
    }

    @Schema(description = "Nhân viên hiện tại; mỗi cơ cấu cộng lại bằng total")
    public record WorkforceStructureResponse(
            LocalDate asOf,
            long total,
            @Schema(description = "Theo phòng ban trực tiếp, không cộng dồn lên cấp trên")
            List<DepartmentCountResponse> byDepartment,
            List<GroupCountResponse> byGender,
            List<GroupCountResponse> byAge,
            List<GroupCountResponse> byTenure,
            List<GroupCountResponse> byContractType) {
    }

    private final WorkforceDashboardService service;

    public WorkforceDashboardController(WorkforceDashboardService service) {
        this.service = service;
    }

    @Operation(summary = "Xu hướng nhân sự theo tháng",
            description = "Tối đa 36 tháng. Lịch sử xét theo phòng ban hiện tại của nhân viên.")
    @GetMapping("/workforce-trend")
    public WorkforceTrendResponse trend(@AuthenticationPrincipal Jwt jwt,
                                        @RequestParam(defaultValue = "12") int months) {
        WorkforceTrend trend = service.trend(RequestActor.companyId(jwt), Long.parseLong(jwt.getSubject()), months);
        return new WorkforceTrendResponse(trend.months().stream()
                .map(m -> new TrendMonthResponse(m.month().toString(), m.asOf(), m.headcount(), m.hires(),
                        m.leavers(), m.turnoverRate()))
                .toList(), trend.unresolvedLeavers());
    }

    @Operation(summary = "Cơ cấu nhân sự hiện tại")
    @GetMapping("/workforce-structure")
    public WorkforceStructureResponse structure(@AuthenticationPrincipal Jwt jwt) {
        WorkforceStructure s = service.structure(RequestActor.companyId(jwt), Long.parseLong(jwt.getSubject()));
        return new WorkforceStructureResponse(s.asOf(), s.total(),
                s.byDepartment().stream()
                        .map(d -> new DepartmentCountResponse(d.departmentId(), d.name(), d.employees()))
                        .toList(),
                toResponse(s.byGender()), toResponse(s.byAge()), toResponse(s.byTenure()),
                toResponse(s.byContractType()));
    }

    private static List<GroupCountResponse> toResponse(List<GroupCount> groups) {
        return groups.stream().map(g -> new GroupCountResponse(g.key(), g.employees())).toList();
    }
}
