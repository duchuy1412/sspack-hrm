package vn.sspack.hrm.employee.domain;

import java.time.LocalDate;

/**
 * Khoảng làm việc của một nhóm hồ sơ có cùng ngày vào làm và ngày nghỉ, dùng để đếm nhân viên tại một ngày
 * (DSH-01).
 *
 * <p>Quy tắc:
 * <ul>
 *   <li>Trạng thái hồ sơ quyết định đã nghỉ hay chưa. Hồ sơ còn ở trạng thái đang làm việc thì vẫn được đếm, kể
 *       cả khi đã ghi trước ngày nghỉ.</li>
 *   <li>Ngày nghỉ ({@code termination_date}) KHÔNG còn được đếm là đang làm: người nghỉ 31/12 là một lượt nghỉ của
 *       tháng 12 và không nằm trong số nhân viên cuối tháng 12. Nhờ vậy luôn có
 *       cuối kỳ = đầu kỳ + tuyển mới − nghỉ việc.</li>
 *   <li>Hồ sơ đã nghỉ mà ngày nghỉ bị thiếu, ở tương lai hoặc trước ngày vào làm thì không biết nghỉ tháng nào:
 *       {@link #isUnresolved} trả true và hồ sơ không được tính vào tháng nào. Nơi dùng phải báo số hồ sơ này.</li>
 * </ul>
 *
 * @param left            trạng thái là đã nghỉ việc hoặc chấm dứt
 * @param terminationDate ngày nghỉ ghi trên hồ sơ, có thể null
 * @param employees       số hồ sơ trong nhóm
 */
public record EmploymentSpan(LocalDate hireDate, boolean left, LocalDate terminationDate, long employees) {

    public boolean isUnresolved(LocalDate today) {
        return left && (terminationDate == null || terminationDate.isAfter(today)
                || terminationDate.isBefore(hireDate));
    }

    /** Đã vào làm và chưa nghỉ tính đến hết ngày {@code date}. */
    public boolean isEmployedOn(LocalDate date) {
        return !hireDate.isAfter(date) && (!left || terminationDate.isAfter(date));
    }

    public boolean isHiredWithin(LocalDate from, LocalDate to) {
        return !hireDate.isBefore(from) && !hireDate.isAfter(to);
    }

    public boolean isLeftWithin(LocalDate from, LocalDate to) {
        return left && !terminationDate.isBefore(from) && !terminationDate.isAfter(to);
    }
}
