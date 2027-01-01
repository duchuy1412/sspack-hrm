package vn.sspack.hrm.employee.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import vn.sspack.hrm.employee.domain.ContractStatus;
import vn.sspack.hrm.employee.domain.ContractType;

/** DTO của API hợp đồng lao động (EMP-02). */
public final class ContractDtos {

    private ContractDtos() {
    }

    static final String SALARY_MESSAGE = "Mức lương là số đồng nguyên, tối đa 15 chữ số";

    @Schema(description = "Hợp đồng lao động")
    public record ContractResponse(
            Long id,
            Long employeeId,
            @Schema(example = "HĐLĐ-2026/011") String contractNo,
            ContractType type,
            LocalDate startDate,
            LocalDate endDate,
            @Schema(description = "Lương cơ bản (đồng)", example = "18450000") BigDecimal baseSalary,
            @Schema(description = "Lương đóng bảo hiểm (đồng)", example = "12000000") BigDecimal insuranceSalary,
            LocalDate signedDate,
            @Schema(description = "Ngày cuối cùng còn hiệu lực khi chấm dứt trước hạn") LocalDate terminatedOn,
            @Schema(description = "Trạng thái tại hôm nay; EXPIRED suy ra từ ngày kết thúc") ContractStatus status,
            @Schema(description = "Số ngày tới ngày kết thúc, null nếu không có thời hạn hoặc không còn hiệu lực")
            Long daysLeft,
            @Schema(description = "Người xem sửa, kích hoạt được") boolean editable,
            @Schema(description = "Người xem chấm dứt được") boolean terminable,
            @Schema(description = "Gửi lại khi ghi để phát hiện sửa trùng") int version,
            OffsetDateTime updatedAt) {
    }

    @Schema(description = "Hợp đồng sắp hết hạn (không có lương)")
    public record ExpiringContractResponse(
            Long contractId,
            String contractNo,
            ContractType type,
            LocalDate endDate,
            long daysLeft,
            Long employeeId,
            String employeeCode,
            String employeeName,
            String departmentName) {
    }

    @Schema(description = "Lập hợp đồng nháp")
    public record CreateContractRequest(
            @NotBlank(message = "Vui lòng nhập số hợp đồng")
            @Size(max = 50, message = "Số hợp đồng tối đa 50 ký tự") String contractNo,
            @NotNull(message = "Vui lòng chọn loại hợp đồng") ContractType type,
            @NotNull(message = "Vui lòng nhập ngày bắt đầu") LocalDate startDate,
            LocalDate endDate,
            @NotNull(message = "Vui lòng nhập lương cơ bản")
            @Positive(message = "Lương cơ bản phải lớn hơn 0")
            @Digits(integer = 15, fraction = 0, message = SALARY_MESSAGE) BigDecimal baseSalary,
            @PositiveOrZero(message = "Lương đóng bảo hiểm không được âm")
            @Digits(integer = 15, fraction = 0, message = SALARY_MESSAGE) BigDecimal insuranceSalary,
            LocalDate signedDate) {
    }

    @Schema(description = "Sửa hợp đồng nháp")
    public record UpdateContractRequest(
            @NotBlank(message = "Vui lòng nhập số hợp đồng")
            @Size(max = 50, message = "Số hợp đồng tối đa 50 ký tự") String contractNo,
            @NotNull(message = "Vui lòng chọn loại hợp đồng") ContractType type,
            @NotNull(message = "Vui lòng nhập ngày bắt đầu") LocalDate startDate,
            LocalDate endDate,
            @NotNull(message = "Vui lòng nhập lương cơ bản")
            @Positive(message = "Lương cơ bản phải lớn hơn 0")
            @Digits(integer = 15, fraction = 0, message = SALARY_MESSAGE) BigDecimal baseSalary,
            @PositiveOrZero(message = "Lương đóng bảo hiểm không được âm")
            @Digits(integer = 15, fraction = 0, message = SALARY_MESSAGE) BigDecimal insuranceSalary,
            LocalDate signedDate,
            @NotNull(message = "Thiếu phiên bản dữ liệu") Integer version) {
    }

    @Schema(description = "Kích hoạt hợp đồng nháp")
    public record ActivateContractRequest(@NotNull(message = "Thiếu phiên bản dữ liệu") Integer version) {
    }

    @Schema(description = "Chấm dứt hợp đồng trước hạn")
    public record TerminateContractRequest(
            @NotNull(message = "Vui lòng nhập ngày chấm dứt") LocalDate terminatedOn,
            @NotNull(message = "Thiếu phiên bản dữ liệu") Integer version) {
    }
}
