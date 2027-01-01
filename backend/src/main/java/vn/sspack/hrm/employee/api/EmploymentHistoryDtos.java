package vn.sspack.hrm.employee.api;

import java.time.LocalDate;
import java.time.OffsetDateTime;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import vn.sspack.hrm.employee.domain.EmploymentEventType;

/** DTO của API quá trình công tác (EMP-03). */
public final class EmploymentHistoryDtos {

    private EmploymentHistoryDtos() {
    }

    @Schema(description = "Một sự kiện trong quá trình công tác. Không có số tiền lương: xem ở hợp đồng.")
    public record EmploymentHistoryResponse(
            Long id,
            EmploymentEventType type,
            LocalDate effectiveDate,
            @Schema(description = "Phòng ban mới, null nếu sự kiện không đổi phòng ban") Long departmentId,
            String departmentName,
            @Schema(description = "Chức danh mới, null nếu sự kiện không đổi chức danh") Long positionId,
            String positionName,
            @Schema(example = "QĐ-2026/031") String decisionNo,
            String note,
            @Schema(description = "Thời điểm ghi nhận") OffsetDateTime createdAt) {
    }

    @Schema(description = "Kết quả ghi nhận sự kiện")
    public record RecordEmploymentEventResponse(
            EmploymentHistoryResponse entry,
            @Schema(description = "Phòng ban hoặc chức danh hiện tại của hồ sơ đã đổi theo sự kiện")
            boolean profileUpdated) {
    }

    @Schema(description = "Ghi nhận sự kiện: TRANSFER cần departmentId; PROMOTION cần positionId, có thể kèm "
            + "departmentId; SALARY_CHANGE không kèm gì")
    public record RecordEmploymentEventRequest(
            @NotNull(message = "Vui lòng chọn loại sự kiện") EmploymentEventType type,
            @NotNull(message = "Vui lòng nhập ngày hiệu lực") LocalDate effectiveDate,
            Long departmentId,
            Long positionId,
            @Size(max = 50, message = "Số quyết định tối đa 50 ký tự") String decisionNo,
            @Size(max = 1000, message = "Ghi chú tối đa 1000 ký tự") String note,
            @Schema(description = "Phiên bản hồ sơ nhân viên đang thấy")
            @NotNull(message = "Thiếu phiên bản dữ liệu") Integer version) {
    }
}
