package vn.sspack.hrm.platform.domain.approval;

/**
 * Quy tắc chọn người duyệt của một cấp. Bản chụp trong đơn đang chạy lưu nguyên record này dạng JSON (cột
 * {@code approval_requests.steps}), nên đổi tên thành phần là đổi dữ liệu đã lưu. Không đánh dấu
 * {@code @Embeddable} ở đây: Hibernate sẽ hiểu danh sách JSON là một cấu trúc nhúng; cấu hình dùng
 * {@link ConfiguredStep}.
 *
 * @param roleId chỉ có khi {@code type} là ROLE, loại khác bị bỏ qua
 * @param userId chỉ có khi {@code type} là USER, loại khác bị bỏ qua
 */
public record ApprovalStep(ApproverType type, Long roleId, Long userId) {

    public ApprovalStep {
        roleId = type == ApproverType.ROLE ? roleId : null;
        userId = type == ApproverType.USER ? userId : null;
    }
}
