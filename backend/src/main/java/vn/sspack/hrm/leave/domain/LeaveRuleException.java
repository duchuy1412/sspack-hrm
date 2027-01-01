package vn.sspack.hrm.leave.domain;

import java.math.BigDecimal;
import java.util.Map;

import org.springframework.http.HttpStatus;

import vn.sspack.hrm.shared.error.ApiException;

/** Vi phạm quy tắc nghỉ phép (LEV), mã lỗi ổn định cho frontend. */
public final class LeaveRuleException extends ApiException {

    private LeaveRuleException(HttpStatus status, String code, String message, Map<String, Object> properties) {
        super(status, code, message, properties);
    }

    private LeaveRuleException(HttpStatus status, String code, String message) {
        this(status, code, message, Map.of());
    }

    // ----------------------------------------------------------------- đơn nghỉ

    static LeaveRuleException rangeInvalid() {
        return new LeaveRuleException(HttpStatus.BAD_REQUEST, "LEAVE_RANGE_INVALID",
                "Ngày kết thúc phải sau hoặc trùng ngày bắt đầu.");
    }

    static LeaveRuleException halfInvalid(String message) {
        return new LeaveRuleException(HttpStatus.BAD_REQUEST, "LEAVE_HALF_DAY_INVALID", message);
    }

    static LeaveRuleException rangeTooLong(int maxDays) {
        return new LeaveRuleException(HttpStatus.BAD_REQUEST, "LEAVE_RANGE_TOO_LONG",
                "Một đơn nghỉ kéo dài tối đa " + maxDays + " ngày. Vui lòng kiểm tra lại năm.",
                Map.of("maxDays", maxDays));
    }

    static LeaveRuleException tooFarInPast(int maxDays) {
        return new LeaveRuleException(HttpStatus.BAD_REQUEST, "LEAVE_TOO_FAR_IN_PAST",
                "Chỉ khai được đơn nghỉ bắt đầu trong vòng " + maxDays + " ngày trước.", Map.of("maxDays", maxDays));
    }

    static LeaveRuleException beforeHireDate() {
        return new LeaveRuleException(HttpStatus.BAD_REQUEST, "LEAVE_BEFORE_HIRE_DATE",
                "Ngày nghỉ không được trước ngày vào làm.");
    }

    static LeaveRuleException noWorkingDay() {
        return new LeaveRuleException(HttpStatus.BAD_REQUEST, "LEAVE_NO_WORKING_DAY",
                "Khoảng đã chọn chỉ có cuối tuần hoặc ngày lễ nên không cần gửi đơn.");
    }

    static LeaveRuleException typeInactive() {
        return new LeaveRuleException(HttpStatus.CONFLICT, "LEAVE_TYPE_INACTIVE",
                "Loại nghỉ này đã tắt. Vui lòng chọn loại khác.");
    }

    static LeaveRuleException tooManyDays(String typeName, BigDecimal maxDays) {
        return new LeaveRuleException(HttpStatus.BAD_REQUEST, "LEAVE_MAX_DAYS_EXCEEDED",
                typeName + " được nghỉ tối đa " + display(maxDays) + " ngày mỗi đơn.",
                Map.of("typeName", typeName, "maxDaysPerRequest", maxDays));
    }

    static LeaveRuleException notPending() {
        return new LeaveRuleException(HttpStatus.CONFLICT, "LEAVE_REQUEST_NOT_PENDING",
                "Đơn nghỉ không còn chờ duyệt.");
    }

    // ----------------------------------------------------------------- loại nghỉ

    static LeaveRuleException typeCodeInvalid() {
        return new LeaveRuleException(HttpStatus.BAD_REQUEST, "LEAVE_TYPE_CODE_INVALID",
                "Mã loại nghỉ gồm 2–30 ký tự: chữ in hoa, chữ số hoặc dấu gạch dưới.");
    }

    static LeaveRuleException typeMaxDaysInvalid() {
        return new LeaveRuleException(HttpStatus.BAD_REQUEST, "LEAVE_TYPE_MAX_DAYS_INVALID",
                "Số ngày tối đa mỗi đơn phải từ 0,5 đến 999,5 và là bội của 0,5.");
    }

    static LeaveRuleException annualTypeLocked() {
        return new LeaveRuleException(HttpStatus.CONFLICT, "LEAVE_TYPE_ANNUAL_LOCKED",
                "Loại Phép năm là nguồn của quỹ phép nên luôn trừ quỹ phép và không tắt được.");
    }

    static LeaveRuleException typeFlagsLocked() {
        return new LeaveRuleException(HttpStatus.CONFLICT, "LEAVE_TYPE_IN_USE",
                "Loại nghỉ đã có đơn nên không đổi được cờ trừ quỹ phép và có lương. Hãy tắt loại này và tạo loại mới.");
    }

    // ----------------------------------------------------------------- quỹ phép

    static LeaveRuleException insufficient(int year, BigDecimal requested, BigDecimal shortage) {
        return new LeaveRuleException(HttpStatus.CONFLICT, "LEAVE_BALANCE_INSUFFICIENT",
                "Quỹ phép năm " + year + " không đủ: cần " + display(requested) + " ngày, còn thiếu "
                        + display(shortage) + " ngày.",
                Map.of("year", year, "requestedDays", requested, "shortageDays", shortage));
    }

    private static String display(BigDecimal days) {
        return days.stripTrailingZeros().toPlainString().replace('.', ',');
    }
}
