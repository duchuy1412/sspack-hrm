package vn.sspack.hrm.leave.domain;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * Tính số ngày nghỉ của một đơn (LEV-02, LEV-06). Hàm thuần, không đọc CSDL.
 *
 * <ul>
 *   <li>Thứ Bảy, Chủ nhật và ngày lễ không tính; nửa ngày rơi vào ngày đó cũng tính 0.</li>
 *   <li>Một ngày: cả hai đầu phải cùng giá trị; FULL là 1, MORNING hoặc AFTERNOON là 0,5.</li>
 *   <li>Nhiều ngày phải liên tục: ngày đầu FULL hoặc AFTERNOON, ngày cuối FULL hoặc MORNING.</li>
 * </ul>
 * Kết quả có thể là 0 khi cả khoảng rơi vào ngày nghỉ; nơi tạo đơn tự quyết định từ chối.
 */
public final class LeaveDayCalculator {

    static final BigDecimal WHOLE = new BigDecimal("1.0");
    static final BigDecimal HALF = new BigDecimal("0.5");
    static final BigDecimal ZERO = new BigDecimal("0.0");

    private LeaveDayCalculator() {
    }

    /** Từng ngày làm việc được nghỉ, theo thứ tự; dùng để trừ quỹ đúng năm và đúng hạn phép cũ. */
    public static List<LeaveDay> workingDays(LocalDate startDate, DayPart startHalf, LocalDate endDate,
                                             DayPart endHalf, Set<LocalDate> holidays) {
        validate(startDate, startHalf, endDate, endHalf);
        List<LeaveDay> days = new ArrayList<>();
        for (LocalDate date = startDate; !date.isAfter(endDate); date = date.plusDays(1)) {
            if (isWeekend(date) || holidays.contains(date)) {
                continue;
            }
            boolean half = (date.equals(startDate) && startHalf != DayPart.FULL)
                    || (date.equals(endDate) && endHalf != DayPart.FULL);
            days.add(new LeaveDay(date, half ? HALF : WHOLE));
        }
        return days;
    }

    /** Tổng số ngày nghỉ, scale 1. */
    public static BigDecimal totalDays(LocalDate startDate, DayPart startHalf, LocalDate endDate, DayPart endHalf,
                                       Set<LocalDate> holidays) {
        return sum(workingDays(startDate, startHalf, endDate, endHalf, holidays));
    }

    public static BigDecimal sum(Collection<LeaveDay> days) {
        return days.stream().map(LeaveDay::amount).reduce(ZERO, BigDecimal::add);
    }

    private static void validate(LocalDate startDate, DayPart startHalf, LocalDate endDate, DayPart endHalf) {
        if (startDate == null || endDate == null || endDate.isBefore(startDate)) {
            throw LeaveRuleException.rangeInvalid();
        }
        if (startHalf == null || endHalf == null) {
            throw LeaveRuleException.halfInvalid("Vui lòng chọn cả ngày, buổi sáng hoặc buổi chiều.");
        }
        if (startDate.equals(endDate)) {
            if (startHalf != endHalf) {
                throw LeaveRuleException.halfInvalid(
                        "Đơn nghỉ trong một ngày phải chọn cùng một giá trị: cả ngày, buổi sáng hoặc buổi chiều.");
            }
            return;
        }
        if (startHalf == DayPart.MORNING) {
            throw LeaveRuleException.halfInvalid(
                    "Đơn nhiều ngày phải liên tục: ngày đầu chỉ được nghỉ cả ngày hoặc buổi chiều.");
        }
        if (endHalf == DayPart.AFTERNOON) {
            throw LeaveRuleException.halfInvalid(
                    "Đơn nhiều ngày phải liên tục: ngày cuối chỉ được nghỉ cả ngày hoặc buổi sáng.");
        }
    }

    private static boolean isWeekend(LocalDate date) {
        return date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY;
    }
}
