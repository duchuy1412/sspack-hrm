package vn.sspack.hrm.leave.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** DTO của API cấu hình nghỉ phép (LEV-01, LEV-06) và quỹ phép. Số ngày là bội của 0,5. */
public final class LeaveDtos {

    private LeaveDtos() {
    }

    // ================================================================= loại nghỉ

    @Schema(description = "Loại nghỉ")
    public record LeaveTypeResponse(
            Long id,
            @Schema(example = "ANNUAL") String code,
            @Schema(example = "Phép năm") String name,
            @Schema(description = "Trừ vào quỹ phép năm") boolean deductBalance,
            @Schema(description = "Công ty trả lương cho ngày nghỉ") boolean paid,
            @Schema(description = "Số ngày tối đa mỗi đơn; null là không giới hạn") BigDecimal maxDaysPerRequest,
            boolean active,
            @Schema(description = "Gửi lại khi sửa để phát hiện sửa trùng") int version) {
    }

    @Schema(description = "Tạo loại nghỉ")
    public record CreateLeaveTypeRequest(
            @NotBlank(message = "Vui lòng nhập mã loại nghỉ")
            @Pattern(regexp = "[A-Za-z][A-Za-z0-9_]{1,29}",
                    message = "Mã gồm 2–30 ký tự: chữ, số hoặc dấu gạch dưới, bắt đầu bằng chữ") String code,
            @NotBlank(message = "Vui lòng nhập tên loại nghỉ")
            @Size(max = 100, message = "Tên loại nghỉ tối đa 100 ký tự") String name,
            @NotNull(message = "Vui lòng chọn có trừ quỹ phép hay không") Boolean deductBalance,
            @NotNull(message = "Vui lòng chọn có lương hay không") Boolean paid,
            BigDecimal maxDaysPerRequest) {
    }

    @Schema(description = "Sửa loại nghỉ; mã không đổi được")
    public record UpdateLeaveTypeRequest(
            @NotBlank(message = "Vui lòng nhập tên loại nghỉ")
            @Size(max = 100, message = "Tên loại nghỉ tối đa 100 ký tự") String name,
            @NotNull(message = "Vui lòng chọn có trừ quỹ phép hay không") Boolean deductBalance,
            @NotNull(message = "Vui lòng chọn có lương hay không") Boolean paid,
            BigDecimal maxDaysPerRequest,
            @NotNull(message = "Thiếu phiên bản dữ liệu") Integer version) {
    }

    @Schema(description = "Bật hoặc tắt loại nghỉ")
    public record LeaveTypeStatusRequest(
            @NotNull(message = "Vui lòng chọn trạng thái") Boolean active,
            @NotNull(message = "Thiếu phiên bản dữ liệu") Integer version) {
    }

    // ================================================================= ngày lễ

    @Schema(description = "Ngày lễ")
    public record HolidayResponse(
            Long id,
            LocalDate date,
            @Schema(example = "Quốc khánh") String name,
            @Schema(description = "Cùng ngày dương lịch mỗi năm nên sao chép được sang năm sau") boolean fixedSolar,
            int version) {
    }

    @Schema(description = "Thêm ngày lễ")
    public record CreateHolidayRequest(
            @NotNull(message = "Vui lòng chọn ngày") LocalDate date,
            @NotBlank(message = "Vui lòng nhập tên ngày lễ")
            @Size(max = 150, message = "Tên ngày lễ tối đa 150 ký tự") String name,
            boolean fixedSolar) {
    }

    @Schema(description = "Sửa ngày lễ")
    public record UpdateHolidayRequest(
            @NotNull(message = "Vui lòng chọn ngày") LocalDate date,
            @NotBlank(message = "Vui lòng nhập tên ngày lễ")
            @Size(max = 150, message = "Tên ngày lễ tối đa 150 ký tự") String name,
            boolean fixedSolar,
            @NotNull(message = "Thiếu phiên bản dữ liệu") Integer version) {
    }

    @Schema(description = "Năm cần thao tác")
    public record YearRequest(@NotNull(message = "Vui lòng chọn năm") Integer year) {
    }

    @Schema(description = "Kết quả sao chép ngày lễ từ năm trước")
    public record CopyHolidaysResponse(
            List<HolidayResponse> copied,
            @Schema(description = "Số ngày cố định đã có sẵn nên bỏ qua") int existing,
            @Schema(description = "Tên các ngày phải nhập tay (âm lịch, nghỉ bù)") List<String> manual) {
    }

    // ================================================================= quỹ phép

    @Schema(description = "Quỹ phép một năm của một nhân viên")
    public record LeaveBalanceResponse(
            int year,
            @Schema(description = "false: số tạm tính theo chính sách, quỹ chưa được tạo") boolean opened,
            @Schema(description = "Được cấp trong năm", example = "12.0") BigDecimal entitledDays,
            @Schema(description = "Chuyển từ năm trước") BigDecimal carriedDays,
            @Schema(description = "Phép năm trước chưa dùng") BigDecimal carriedRemainingDays,
            @Schema(description = "Ngày nghỉ cuối cùng dùng được phép năm trước") LocalDate carryExpireOn,
            @Schema(description = "Đã chuyển sang năm sau") BigDecimal carriedOutDays,
            BigDecimal usedDays,
            @Schema(description = "Đang giữ cho đơn chờ duyệt") BigDecimal pendingDays,
            @Schema(description = "Còn dùng được tại availableAt") BigDecimal availableDays,
            LocalDate availableAt) {
    }

    @Schema(description = "Quỹ phép kèm nhân viên")
    public record EmployeeLeaveBalanceResponse(Long employeeId, String employeeCode, String fullName,
                                               String departmentName, LeaveBalanceResponse balance) {
    }

    @Schema(description = "Kết quả chốt quỹ phép năm")
    public record CloseYearResponse(
            int year,
            @Schema(description = "Số nhân viên đang làm việc") int employees,
            @Schema(description = "Số quỹ vừa tạo") int opened,
            @Schema(description = "Số người được chuyển phép lần này") int carriedEmployees,
            @Schema(description = "Tổng số ngày chuyển lần này") BigDecimal carriedDays,
            @Schema(description = "Số người không có quỹ năm trước nên không có gì để chuyển") int withoutPrevious) {
    }
}
