package vn.sspack.hrm.employee.domain;

import org.springframework.http.HttpStatus;

import vn.sspack.hrm.shared.error.ApiException;

/** Vi phạm quy tắc quá trình công tác (EMP-03), mã lỗi ổn định cho frontend. */
public final class EmploymentHistoryRuleException extends ApiException {

    private EmploymentHistoryRuleException(HttpStatus status, String code, String message) {
        super(status, code, message);
    }

    static EmploymentHistoryRuleException typeNotAllowed() {
        return new EmploymentHistoryRuleException(HttpStatus.BAD_REQUEST, "EMPLOYMENT_HISTORY_TYPE_NOT_ALLOWED",
                "Chỉ ghi trực tiếp được điều chuyển, bổ nhiệm và điều chỉnh lương.");
    }

    static EmploymentHistoryRuleException departmentRequired() {
        return new EmploymentHistoryRuleException(HttpStatus.BAD_REQUEST, "EMPLOYMENT_HISTORY_DEPARTMENT_REQUIRED",
                "Vui lòng chọn phòng ban mới.");
    }

    static EmploymentHistoryRuleException positionRequired() {
        return new EmploymentHistoryRuleException(HttpStatus.BAD_REQUEST, "EMPLOYMENT_HISTORY_POSITION_REQUIRED",
                "Vui lòng chọn chức danh mới.");
    }

    static EmploymentHistoryRuleException fieldsNotAllowed() {
        return new EmploymentHistoryRuleException(HttpStatus.BAD_REQUEST, "EMPLOYMENT_HISTORY_FIELDS_NOT_ALLOWED",
                "Điều chuyển chỉ đổi phòng ban; điều chỉnh lương không kèm phòng ban hay chức danh.");
    }

    static EmploymentHistoryRuleException beforeHire() {
        return new EmploymentHistoryRuleException(HttpStatus.BAD_REQUEST, "EMPLOYMENT_HISTORY_BEFORE_HIRE",
                "Ngày hiệu lực không được trước ngày vào làm.");
    }

    static EmploymentHistoryRuleException inFuture() {
        return new EmploymentHistoryRuleException(HttpStatus.BAD_REQUEST, "EMPLOYMENT_HISTORY_DATE_IN_FUTURE",
                "Chưa hỗ trợ ngày hiệu lực trong tương lai. Hãy ghi nhận khi đến ngày hiệu lực.");
    }

    static EmploymentHistoryRuleException employeeLeft() {
        return new EmploymentHistoryRuleException(HttpStatus.CONFLICT, "EMPLOYMENT_HISTORY_EMPLOYEE_LEFT",
                "Nhân viên đã nghỉ việc, không ghi thêm quá trình công tác được.");
    }
}
