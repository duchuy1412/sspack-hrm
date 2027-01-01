package vn.sspack.hrm.leave.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.sspack.hrm.leave.domain.DayPart.AFTERNOON;
import static vn.sspack.hrm.leave.domain.DayPart.FULL;
import static vn.sspack.hrm.leave.domain.DayPart.MORNING;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Tháng 11/2026: 02 là thứ Hai, 07–08 là cuối tuần. */
class LeaveDayCalculatorTest {

    private static final LocalDate MON = LocalDate.of(2026, 11, 2);
    private static final LocalDate FRI = LocalDate.of(2026, 11, 6);
    private static final LocalDate SAT = LocalDate.of(2026, 11, 7);
    private static final LocalDate SUN = LocalDate.of(2026, 11, 8);
    private static final LocalDate NEXT_MON = LocalDate.of(2026, 11, 9);

    @ParameterizedTest(name = "{0}/{1} → {2}/{3}: {4}")
    @CsvSource({
            // một ngày
            "2026-11-02,FULL,2026-11-02,FULL,1.0",
            "2026-11-02,MORNING,2026-11-02,MORNING,0.5",
            "2026-11-02,AFTERNOON,2026-11-02,AFTERNOON,0.5",
            // nhiều ngày trong tuần
            "2026-11-02,FULL,2026-11-03,FULL,2.0",
            "2026-11-02,AFTERNOON,2026-11-03,MORNING,1.0",
            "2026-11-02,AFTERNOON,2026-11-06,FULL,4.5",
            "2026-11-02,FULL,2026-11-06,MORNING,4.5",
            "2026-11-02,AFTERNOON,2026-11-06,MORNING,4.0",
            // vắt qua cuối tuần
            "2026-11-06,FULL,2026-11-09,FULL,2.0",
            "2026-11-06,AFTERNOON,2026-11-09,MORNING,1.0",
            "2026-11-02,FULL,2026-11-15,FULL,10.0",
            // đầu hoặc cuối rơi vào cuối tuần: nửa ngày đó tính 0
            "2026-11-07,AFTERNOON,2026-11-09,FULL,1.0",
            "2026-11-06,FULL,2026-11-08,MORNING,1.0",
            "2026-11-07,MORNING,2026-11-07,MORNING,0.0",
            "2026-11-07,FULL,2026-11-08,FULL,0.0",
            // vắt qua năm
            "2026-12-31,FULL,2027-01-01,FULL,2.0",
    })
    void withoutHolidays(LocalDate start, DayPart startHalf, LocalDate end, DayPart endHalf, BigDecimal expected) {
        BigDecimal total = LeaveDayCalculator.totalDays(start, startHalf, end, endHalf, Set.of());

        assertThat(total).isEqualByComparingTo(expected);
        assertThat(total.scale()).isEqualTo(1);
    }

    @Test
    @DisplayName("Ngày lễ không tính, kể cả khi nửa ngày đầu hoặc cuối rơi vào lễ")
    void holidays() {
        LocalDate wed = MON.plusDays(2);

        assertThat(LeaveDayCalculator.totalDays(MON, FULL, FRI, FULL, Set.of(wed))).isEqualByComparingTo("4");
        assertThat(LeaveDayCalculator.totalDays(MON, AFTERNOON, wed, FULL, Set.of(MON))).isEqualByComparingTo("2");
        assertThat(LeaveDayCalculator.totalDays(MON, FULL, wed, MORNING, Set.of(wed))).isEqualByComparingTo("2");
        assertThat(LeaveDayCalculator.totalDays(MON, MORNING, MON, MORNING, Set.of(MON))).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("Ngày lễ trùng cuối tuần không bị trừ hai lần; lễ ngoài khoảng không ảnh hưởng")
    void holidayOnWeekendOrOutside() {
        assertThat(LeaveDayCalculator.totalDays(FRI, FULL, NEXT_MON, FULL, Set.of(SAT, SUN, NEXT_MON.plusDays(1))))
                .isEqualByComparingTo("2");
    }

    @Test
    void workingDaysListsEachDayWithAmount() {
        assertThat(LeaveDayCalculator.workingDays(FRI, AFTERNOON, NEXT_MON, FULL, Set.of())).containsExactly(
                new LeaveDay(FRI, new BigDecimal("0.5")), new LeaveDay(NEXT_MON, new BigDecimal("1.0")));
    }

    @Test
    @DisplayName("Nhiều ngày phải liên tục: đầu không được MORNING, cuối không được AFTERNOON")
    void multiDayMustBeContinuous() {
        assertRejected(MON, MORNING, FRI, FULL, "LEAVE_HALF_DAY_INVALID");
        assertRejected(MON, FULL, FRI, AFTERNOON, "LEAVE_HALF_DAY_INVALID");
    }

    @Test
    @DisplayName("Một ngày: hai đầu khác nhau hoặc thiếu đều bị từ chối")
    void singleDayMustMatch() {
        assertRejected(MON, MORNING, MON, AFTERNOON, "LEAVE_HALF_DAY_INVALID");
        assertRejected(MON, FULL, MON, MORNING, "LEAVE_HALF_DAY_INVALID");
        assertRejected(MON, null, MON, FULL, "LEAVE_HALF_DAY_INVALID");
        assertRejected(MON, FULL, MON, null, "LEAVE_HALF_DAY_INVALID");
    }

    @Test
    void rangeMustNotBeInverted() {
        assertRejected(FRI, FULL, MON, FULL, "LEAVE_RANGE_INVALID");
        assertRejected(null, FULL, MON, FULL, "LEAVE_RANGE_INVALID");
        assertRejected(MON, FULL, null, FULL, "LEAVE_RANGE_INVALID");
    }

    private static void assertRejected(LocalDate start, DayPart startHalf, LocalDate end, DayPart endHalf,
                                       String code) {
        assertThatThrownBy(() -> LeaveDayCalculator.totalDays(start, startHalf, end, endHalf, Set.of()))
                .isInstanceOfSatisfying(LeaveRuleException.class, e -> assertThat(e.code()).isEqualTo(code));
    }
}
