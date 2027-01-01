package vn.sspack.hrm.leave.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import vn.sspack.hrm.leave.application.LeaveRequestService.ExclusionReason;
import vn.sspack.hrm.leave.domain.DayPart;
import vn.sspack.hrm.leave.domain.LeaveRequestStatus;
import vn.sspack.hrm.platform.application.approval.ApprovalGateway.Decision;

/** DTO của API đơn nghỉ (LEV-02, LEV-03). Số ngày là bội của 0,5. */
public final class LeaveRequestDtos {

    /** Mỗi đơn chạy một transaction riêng nên giới hạn để một lượt gọi không kéo dài. */
    static final int MAX_BATCH = 50;

    private LeaveRequestDtos() {
    }

    @Schema(description = "Xem trước đơn nghỉ")
    public record PreviewLeaveRequest(
            @NotNull(message = "Vui lòng chọn loại nghỉ") Long leaveTypeId,
            @NotNull(message = "Vui lòng chọn ngày bắt đầu") LocalDate startDate,
            @NotNull(message = "Vui lòng chọn buổi của ngày bắt đầu") DayPart startHalf,
            @NotNull(message = "Vui lòng chọn ngày kết thúc") LocalDate endDate,
            @NotNull(message = "Vui lòng chọn buổi của ngày kết thúc") DayPart endHalf) {
    }

    @Schema(description = "Gửi đơn nghỉ. Một ngày: hai buổi phải giống nhau. Nhiều ngày: ngày đầu FULL hoặc "
            + "AFTERNOON, ngày cuối FULL hoặc MORNING.")
    public record SubmitLeaveRequest(
            @NotNull(message = "Vui lòng chọn loại nghỉ") Long leaveTypeId,
            @NotNull(message = "Vui lòng chọn ngày bắt đầu") LocalDate startDate,
            @NotNull(message = "Vui lòng chọn buổi của ngày bắt đầu") DayPart startHalf,
            @NotNull(message = "Vui lòng chọn ngày kết thúc") LocalDate endDate,
            @NotNull(message = "Vui lòng chọn buổi của ngày kết thúc") DayPart endHalf,
            @Size(max = 1000, message = "Lý do tối đa 1000 ký tự") String reason) {
    }

    @Schema(description = "Kết quả xem trước")
    public record LeavePreviewResponse(
            @Schema(description = "Số ngày nghỉ sau khi trừ cuối tuần, ngày lễ; 0 thì không gửi được")
            BigDecimal totalDays,
            List<ExcludedDayResponse> excludedDays,
            boolean deductBalance,
            @Schema(description = "Số ngày phép còn thiếu; lớn hơn 0 thì không gửi được") BigDecimal shortageDays) {
    }

    @Schema(description = "Ngày không tính vào số ngày nghỉ")
    public record ExcludedDayResponse(LocalDate date, ExclusionReason reason) {
    }

    @Schema(description = "Đơn nghỉ")
    public record LeaveRequestResponse(
            Long id, Long employeeId, String employeeCode, String employeeName, String departmentName,
            Long leaveTypeId, String leaveTypeName, boolean deductBalance,
            LocalDate startDate, DayPart startHalf, LocalDate endDate, DayPart endHalf, BigDecimal totalDays,
            @Schema(description = "Luôn null ở danh sách theo phạm vi, trừ đơn của chính người xem") String reason,
            LeaveRequestStatus status, OffsetDateTime createdAt) {
    }

    @Schema(description = "Đơn nghỉ kèm tiến trình duyệt")
    public record LeaveRequestDetailResponse(LeaveRequestResponse request, List<ApprovalStepResponse> steps) {
    }

    @Schema(description = "Một cấp duyệt")
    public record ApprovalStepResponse(
            int step,
            @Schema(description = "Rỗng khi cấp chưa tới lượt") List<String> approverNames,
            @Schema(description = "null khi chưa quyết định") Decision decision,
            String decidedByName, String comment, OffsetDateTime decidedAt) {
    }

    // ================================================================= duyệt (LEV-03)

    @Schema(description = "Đơn đang chờ tôi duyệt")
    public record PendingLeaveResponse(
            LeaveRequestResponse request,
            @Schema(description = "Gửi lại khi duyệt hoặc từ chối") int currentStep,
            int totalSteps) {
    }

    @Schema(description = "Duyệt một đơn")
    public record ApproveLeaveRequest(
            @Schema(description = "Cấp đang hiển thị; đơn đã sang cấp khác thì trả 409")
            @NotNull(message = "Thiếu cấp duyệt") @Min(value = 1, message = "Cấp duyệt không hợp lệ") Integer step,
            @Size(max = 1000, message = "Ghi chú tối đa 1000 ký tự") String comment) {
    }

    @Schema(description = "Từ chối một đơn")
    public record RejectLeaveRequest(
            @NotNull(message = "Thiếu cấp duyệt") @Min(value = 1, message = "Cấp duyệt không hợp lệ") Integer step,
            @NotBlank(message = "Vui lòng nhập lý do từ chối")
            @Size(max = 1000, message = "Lý do tối đa 1000 ký tự") String reason) {
    }

    @Schema(description = "Duyệt nhiều đơn")
    public record ApproveBatchRequest(
            @NotEmpty(message = "Vui lòng chọn ít nhất một đơn")
            @Size(max = MAX_BATCH, message = "Mỗi lần duyệt tối đa " + MAX_BATCH + " đơn")
            List<@Valid @NotNull BatchItem> items) {
    }

    public record BatchItem(@NotNull(message = "Thiếu mã đơn") Long id,
                            @NotNull(message = "Thiếu cấp duyệt") Integer step) {
    }

    @Schema(description = "Kết quả từng đơn, theo thứ tự gửi lên")
    public record BatchResultResponse(List<BatchItemResponse> results) {
    }

    public record BatchItemResponse(
            Long id, boolean approved,
            @Schema(description = "Mã lỗi; null khi duyệt được") String errorCode,
            String errorMessage) {
    }
}
