package vn.sspack.hrm.leave.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Quy tắc của loại nghỉ (LEV-01) và ngày lễ (LEV-06). */
class LeaveCatalogTest {

    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-11-20T08:00:00+07:00");

    private static LeaveType type(String code, boolean deduct) {
        return LeaveType.create(1L, code, " Loại thử ", deduct, true, new BigDecimal("3"), NOW);
    }

    @Test
    void createNormalizes() {
        LeaveType type = type(" wedding_1 ", false);

        assertThat(type.getCode()).isEqualTo("WEDDING_1");
        assertThat(type.getName()).isEqualTo("Loại thử");
        assertThat(type.getMaxDaysPerRequest()).isEqualTo(new BigDecimal("3.0"));
        assertThat(type.isActive()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "A", "1AB", "A-B", "NGHỈ"})
    void invalidCode(String code) {
        assertCode("LEAVE_TYPE_CODE_INVALID", () -> type(code, false));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "0.3", "1000"})
    void invalidMaxDays(String value) {
        assertCode("LEAVE_TYPE_MAX_DAYS_INVALID",
                () -> LeaveType.create(1L, "TEST", "Thử", false, true, new BigDecimal(value), NOW));
    }

    @Test
    @DisplayName("Loại đã có đơn: đổi tên và số ngày tối đa được, đổi cờ thì không")
    void usedTypeKeepsFlags() {
        LeaveType type = type("TEST", false);

        type.update("Tên mới", false, true, null, true, NOW);

        assertThat(type.getName()).isEqualTo("Tên mới");
        assertThat(type.getMaxDaysPerRequest()).isNull();
        assertCode("LEAVE_TYPE_IN_USE", () -> type.update("X", true, true, null, true, NOW));
        assertCode("LEAVE_TYPE_IN_USE", () -> type.update("X", false, false, null, true, NOW));
        type.update("X", true, false, null, false, NOW);
        assertThat(type.isDeductBalance()).isTrue();
        assertThat(type.isPaid()).isFalse();
    }

    @Test
    @DisplayName("Phép năm luôn trừ quỹ và không tắt được; loại khác tắt, bật được")
    void annualIsLocked() {
        LeaveType annual = type(LeaveType.ANNUAL, true);

        assertCode("LEAVE_TYPE_ANNUAL_LOCKED", () -> annual.setActive(false, NOW));
        assertCode("LEAVE_TYPE_ANNUAL_LOCKED", () -> annual.update("Phép", false, true, null, false, NOW));

        LeaveType other = type("TEST", false);
        other.setActive(false, NOW);
        assertThat(other.isActive()).isFalse();
    }

    @Test
    @DisplayName("Chỉ ngày dương lịch cố định có ngày tương ứng ở năm khác; 29/02 bị bỏ qua ở năm không nhuận")
    void holidayDateInYear() {
        assertThat(Holiday.create(1L, LocalDate.of(2026, 9, 2), " Quốc khánh ", true, NOW).dateIn(2027))
                .contains(LocalDate.of(2027, 9, 2));
        assertThat(Holiday.create(1L, LocalDate.of(2026, 2, 17), "Mùng 1", false, NOW).dateIn(2027)).isEmpty();
        assertThat(Holiday.create(1L, LocalDate.of(2028, 2, 29), "Kỷ niệm", true, NOW).dateIn(2029)).isEmpty();
    }

    private static void assertCode(String code, ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(LeaveRuleException.class, e -> assertThat(e.code()).isEqualTo(code));
    }
}
