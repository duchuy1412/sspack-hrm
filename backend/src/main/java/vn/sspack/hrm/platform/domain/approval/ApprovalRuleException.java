package vn.sspack.hrm.platform.domain.approval;

import java.util.Map;

import org.springframework.http.HttpStatus;

import vn.sspack.hrm.shared.error.ApiException;

/** Vi phạm quy tắc phê duyệt (PLT-06), mã lỗi ổn định cho frontend. */
public final class ApprovalRuleException extends ApiException {

    private ApprovalRuleException(HttpStatus status, String code, String message, Map<String, Object> properties) {
        super(status, code, message, properties);
    }

    private ApprovalRuleException(HttpStatus status, String code, String message) {
        this(status, code, message, Map.of());
    }

    // ---------------------------------------------------------------- đơn đang chạy

    /** Loại đơn chưa cấu hình hoặc luồng đang tắt: với người gửi là cùng một tình huống. */
    public static ApprovalRuleException workflowInactive() {
        return new ApprovalRuleException(HttpStatus.UNPROCESSABLE_ENTITY, "APPROVAL_WORKFLOW_INACTIVE",
                "Loại đơn này chưa có luồng phê duyệt đang bật. Vui lòng liên hệ bộ phận Nhân sự.");
    }

    static ApprovalRuleException noApprover() {
        return new ApprovalRuleException(HttpStatus.UNPROCESSABLE_ENTITY, "APPROVAL_NO_APPROVER",
                "Không tìm được người duyệt cho đơn này. Vui lòng liên hệ bộ phận Nhân sự.");
    }

    static ApprovalRuleException alreadyDecided() {
        return new ApprovalRuleException(HttpStatus.CONFLICT, "APPROVAL_ALREADY_DECIDED",
                "Đơn đã được xử lý xong, không thao tác được nữa.");
    }

    static ApprovalRuleException stepChanged() {
        return new ApprovalRuleException(HttpStatus.CONFLICT, "APPROVAL_STEP_CHANGED",
                "Đơn vừa chuyển sang cấp duyệt khác. Hãy tải lại trang để xem trạng thái mới.");
    }

    static ApprovalRuleException notApprover() {
        return new ApprovalRuleException(HttpStatus.FORBIDDEN, "APPROVAL_NOT_APPROVER",
                "Bạn không phải người duyệt của cấp hiện tại.");
    }

    static ApprovalRuleException notRequester() {
        return new ApprovalRuleException(HttpStatus.FORBIDDEN, "APPROVAL_NOT_REQUESTER",
                "Chỉ người gửi mới rút được đơn.");
    }

    static ApprovalRuleException commentRequired() {
        return new ApprovalRuleException(HttpStatus.UNPROCESSABLE_ENTITY, "APPROVAL_COMMENT_REQUIRED",
                "Vui lòng nhập lý do từ chối.");
    }

    static ApprovalRuleException commentTooLong(int max) {
        return new ApprovalRuleException(HttpStatus.UNPROCESSABLE_ENTITY, "APPROVAL_COMMENT_TOO_LONG",
                "Ý kiến tối đa " + max + " ký tự.", Map.of("max", max));
    }

    // ---------------------------------------------------------------- cấu hình

    static ApprovalRuleException nameInvalid(int max) {
        return new ApprovalRuleException(HttpStatus.BAD_REQUEST, "APPROVAL_NAME_INVALID",
                "Vui lòng nhập tên luồng (tối đa " + max + " ký tự).", Map.of("max", max));
    }

    static ApprovalRuleException stepCountInvalid(int max) {
        return new ApprovalRuleException(HttpStatus.BAD_REQUEST, "APPROVAL_STEP_COUNT_INVALID",
                "Luồng phê duyệt phải có từ 1 đến " + max + " cấp.", Map.of("max", max));
    }

    public static ApprovalRuleException stepOrderInvalid() {
        return new ApprovalRuleException(HttpStatus.BAD_REQUEST, "APPROVAL_STEP_ORDER_INVALID",
                "Số thứ tự các cấp phải liên tục, bắt đầu từ 1.");
    }

    static ApprovalRuleException roleRequired(int step) {
        return new ApprovalRuleException(HttpStatus.BAD_REQUEST, "APPROVAL_STEP_ROLE_REQUIRED",
                "Cấp " + step + ": vui lòng chọn vai trò duyệt.", Map.of("step", step));
    }

    static ApprovalRuleException userRequired(int step) {
        return new ApprovalRuleException(HttpStatus.BAD_REQUEST, "APPROVAL_STEP_USER_REQUIRED",
                "Cấp " + step + ": vui lòng chọn tài khoản duyệt.", Map.of("step", step));
    }
}
