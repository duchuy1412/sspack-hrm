package vn.sspack.hrm.employee.domain;

/** Trạng thái hợp đồng (cột {@code contracts.status}). */
public enum ContractStatus {
    /** Nháp: sửa tự do, chưa có hiệu lực. */
    DRAFT,
    /** Đã kích hoạt. Chỉ còn hiệu lực khi chưa qua ngày kết thúc, xem {@link Contract#statusOn}. */
    ACTIVE,
    /** Hết hạn: suy ra từ ngày kết thúc khi đọc, ứng dụng không ghi giá trị này xuống CSDL. */
    EXPIRED,
    /** Chấm dứt trước hạn, có ngày chấm dứt. */
    TERMINATED
}
