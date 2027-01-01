package vn.sspack.hrm.employee.domain;

import org.springframework.http.HttpStatus;

import vn.sspack.hrm.shared.error.ApiException;

/** Vi phạm quy tắc hợp đồng lao động (EMP-02), mã lỗi ổn định cho frontend. */
public final class ContractRuleException extends ApiException {

    private ContractRuleException(HttpStatus status, String code, String message) {
        super(status, code, message);
    }

    static ContractRuleException numberInvalid() {
        return new ContractRuleException(HttpStatus.BAD_REQUEST, "CONTRACT_NO_INVALID",
                "Vui lòng nhập số hợp đồng (tối đa 50 ký tự).");
    }

    static ContractRuleException endDateRequired() {
        return new ContractRuleException(HttpStatus.BAD_REQUEST, "CONTRACT_END_DATE_REQUIRED",
                "Hợp đồng thử việc và xác định thời hạn phải có ngày kết thúc.");
    }

    static ContractRuleException endDateNotAllowed() {
        return new ContractRuleException(HttpStatus.BAD_REQUEST, "CONTRACT_END_DATE_NOT_ALLOWED",
                "Hợp đồng không xác định thời hạn không có ngày kết thúc.");
    }

    static ContractRuleException endBeforeStart() {
        return new ContractRuleException(HttpStatus.BAD_REQUEST, "CONTRACT_END_BEFORE_START",
                "Ngày kết thúc không được trước ngày bắt đầu.");
    }

    static ContractRuleException startBeforeHire() {
        return new ContractRuleException(HttpStatus.BAD_REQUEST, "CONTRACT_START_BEFORE_HIRE",
                "Ngày bắt đầu hợp đồng không được trước ngày vào làm.");
    }

    static ContractRuleException salaryInvalid() {
        return new ContractRuleException(HttpStatus.BAD_REQUEST, "CONTRACT_SALARY_INVALID",
                "Lương là số đồng nguyên, tối đa 15 chữ số; lương cơ bản phải lớn hơn 0.");
    }

    static ContractRuleException signedDateInFuture() {
        return new ContractRuleException(HttpStatus.BAD_REQUEST, "CONTRACT_SIGNED_DATE_INVALID",
                "Ngày ký không được ở tương lai.");
    }

    static ContractRuleException notDraft() {
        return new ContractRuleException(HttpStatus.CONFLICT, "CONTRACT_NOT_DRAFT",
                "Chỉ sửa hoặc kích hoạt được hợp đồng nháp.");
    }

    static ContractRuleException notActive() {
        return new ContractRuleException(HttpStatus.CONFLICT, "CONTRACT_NOT_ACTIVE",
                "Chỉ chấm dứt được hợp đồng đang hiệu lực.");
    }

    static ContractRuleException terminationDateInvalid() {
        return new ContractRuleException(HttpStatus.BAD_REQUEST, "CONTRACT_TERMINATION_DATE_INVALID",
                "Ngày chấm dứt phải từ ngày bắt đầu hợp đồng đến hôm nay. Hợp đồng chưa bắt đầu thì chọn hôm nay.");
    }
}
