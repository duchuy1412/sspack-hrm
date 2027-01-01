package vn.sspack.hrm.employee.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** DSH-01, DSH-02: biên của nhóm tuổi, nhóm thâm niên và khoảng làm việc. */
class WorkforceBandsTest {

    static final LocalDate TODAY = LocalDate.of(2026, 11, 9);

    @ParameterizedTest
    @CsvSource({
            "2001-11-10, UNDER_25", "2001-11-09, FROM_25_TO_34",
            "1991-11-10, FROM_25_TO_34", "1991-11-09, FROM_35_TO_44",
            "1981-11-10, FROM_35_TO_44", "1981-11-09, FROM_45_TO_54",
            "1971-11-10, FROM_45_TO_54", "1971-11-09, FROM_55"})
    @DisplayName("Nhóm tuổi đổi đúng vào ngày sinh nhật")
    void age(LocalDate dateOfBirth, AgeBand expected) {
        assertThat(AgeBand.of(dateOfBirth, TODAY)).isEqualTo(expected);
    }

    @Test
    @DisplayName("Thiếu ngày sinh: chưa có thông tin; sinh 29/02 tròn tuổi vào 01/03 năm thường")
    void ageSpecialCases() {
        assertThat(AgeBand.of(null, TODAY)).isEqualTo(AgeBand.UNKNOWN);
        LocalDate leap = LocalDate.of(2000, 2, 29);
        assertThat(AgeBand.of(leap, LocalDate.of(2025, 2, 28))).isEqualTo(AgeBand.UNDER_25);
        assertThat(AgeBand.of(leap, LocalDate.of(2025, 3, 1))).isEqualTo(AgeBand.FROM_25_TO_34);
    }

    @ParameterizedTest
    @CsvSource({
            "2026-11-09, UNDER_1_YEAR", "2025-11-10, UNDER_1_YEAR",
            "2025-11-09, FROM_1_TO_3_YEARS", "2023-11-10, FROM_1_TO_3_YEARS",
            "2023-11-09, FROM_3_TO_5_YEARS", "2021-11-10, FROM_3_TO_5_YEARS",
            "2021-11-09, FROM_5_TO_10_YEARS", "2016-11-10, FROM_5_TO_10_YEARS",
            "2016-11-09, FROM_10_YEARS"})
    @DisplayName("Nhóm thâm niên đổi đúng vào ngày tròn năm")
    void tenure(LocalDate hireDate, TenureBand expected) {
        assertThat(TenureBand.of(hireDate, TODAY)).isEqualTo(expected);
    }

    @Test
    @DisplayName("Được đếm từ ngày vào làm đến hết ngày trước ngày nghỉ")
    void employedUntilDayBeforeTermination() {
        LocalDate hire = LocalDate.of(2026, 1, 15);
        LocalDate end = LocalDate.of(2026, 3, 31);
        EmploymentSpan span = new EmploymentSpan(hire, true, end, 1);

        assertThat(span.isEmployedOn(hire.minusDays(1))).isFalse();
        assertThat(span.isEmployedOn(hire)).isTrue();
        assertThat(span.isEmployedOn(end.minusDays(1))).isTrue();
        assertThat(span.isEmployedOn(end)).isFalse();
        assertThat(span.isHiredWithin(hire, hire)).isTrue();
        assertThat(span.isHiredWithin(hire.plusDays(1), end)).isFalse();
        assertThat(span.isLeftWithin(end, end)).isTrue();
        assertThat(span.isLeftWithin(hire, end.minusDays(1))).isFalse();
    }

    @Test
    @DisplayName("Trạng thái quyết định: đang làm việc thì bỏ qua ngày nghỉ ghi trước")
    void statusWins() {
        EmploymentSpan span = new EmploymentSpan(LocalDate.of(2026, 1, 1), false, LocalDate.of(2026, 2, 1), 1);
        assertThat(span.isUnresolved(TODAY)).isFalse();
        assertThat(span.isEmployedOn(TODAY)).isTrue();
        assertThat(span.isLeftWithin(LocalDate.of(2026, 1, 1), TODAY)).isFalse();
    }

    @Test
    @DisplayName("Đã nghỉ mà ngày nghỉ thiếu, ở tương lai hoặc trước ngày vào làm: không xác định")
    void unresolved() {
        LocalDate hire = LocalDate.of(2026, 1, 15);
        assertThat(new EmploymentSpan(hire, true, null, 1).isUnresolved(TODAY)).isTrue();
        assertThat(new EmploymentSpan(hire, true, TODAY.plusDays(1), 1).isUnresolved(TODAY)).isTrue();
        assertThat(new EmploymentSpan(hire, true, hire.minusDays(1), 1).isUnresolved(TODAY)).isTrue();
        assertThat(new EmploymentSpan(hire, true, TODAY, 1).isUnresolved(TODAY)).isFalse();
        assertThat(new EmploymentSpan(hire, true, hire, 1).isUnresolved(TODAY)).isFalse();
    }
}
