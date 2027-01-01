package vn.sspack.hrm.employee.domain;

/** Loại hợp đồng lao động (cột {@code contracts.contract_type}). */
public enum ContractType {
    /** Thử việc, có ngày kết thúc. */
    PROBATION,
    /** Xác định thời hạn, có ngày kết thúc. */
    FIXED_TERM,
    /** Không xác định thời hạn, không có ngày kết thúc. */
    INDEFINITE
}
