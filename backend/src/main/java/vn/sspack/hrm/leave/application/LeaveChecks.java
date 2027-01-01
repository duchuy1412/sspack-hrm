package vn.sspack.hrm.leave.application;

import org.springframework.http.HttpStatus;

import vn.sspack.hrm.shared.error.ApiException;

/** Kiểm tra dùng chung của các service nghỉ phép: phiên bản dữ liệu và năm. */
final class LeaveChecks {

    private static final int MIN_YEAR = 2000;
    private static final int MAX_YEAR = 2100;

    private LeaveChecks() {
    }

    static void version(int current, int expected) {
        if (current != expected) {
            throw new ApiException(HttpStatus.CONFLICT, "CONCURRENT_MODIFICATION",
                    "Dữ liệu vừa được người khác thay đổi. Vui lòng tải lại và thử lại.");
        }
    }

    static void year(int year) {
        if (year < MIN_YEAR || year > MAX_YEAR) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "LEAVE_YEAR_INVALID",
                    "Năm phải trong khoảng " + MIN_YEAR + "–" + MAX_YEAR + ".");
        }
    }
}
