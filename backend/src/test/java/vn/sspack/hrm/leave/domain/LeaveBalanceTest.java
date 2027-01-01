package vn.sspack.hrm.leave.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import vn.sspack.hrm.leave.domain.LeaveBalance.Allocation;
import vn.sspack.hrm.leave.domain.LeaveBalanceTransaction.Type;

class LeaveBalanceTest {

    private static final LocalDate EXPIRY = LocalDate.of(2027, 3, 31);
    private static final LocalDate MARCH = LocalDate.of(2027, 3, 1);
    private static final LocalDate APRIL = LocalDate.of(2027, 4, 1);

    private static LeaveBalance balance(String entitled, String carried) {
        LeaveBalance balance = LeaveBalance.open(1L, 2L, 2027, new BigDecimal(entitled));
        if (!"0".equals(carried)) {
            balance.receiveCarry(new BigDecimal(carried), EXPIRY);
        }
        return balance;
    }

    /** {@code count} ngày nguyên liên tiếp từ {@code from}. */
    private static List<LeaveDay> days(LocalDate from, int count) {
        return IntStream.range(0, count).mapToObj(i -> new LeaveDay(from.plusDays(i), new BigDecimal("1.0"))).toList();
    }

    @Test
    @DisplayName("Phép cũ dùng được đến hết ngày hết hạn, từ hôm sau thì không")
    void availabilityByDate() {
        LeaveBalance balance = balance("12", "3");

        assertThat(balance.availableOn(EXPIRY)).isEqualByComparingTo("15");
        assertThat(balance.availableOn(EXPIRY.plusDays(1))).isEqualByComparingTo("12");
        assertThat(balance("12", "0").availableOn(MARCH)).isEqualByComparingTo("12");
    }

    @Test
    @DisplayName("Giữ trước hạn lấy phép cũ trước; duyệt thì chuyển sang đã dùng")
    void holdThenDeduct() {
        LeaveBalance balance = balance("12", "3");

        Allocation held = balance.hold(days(MARCH, 4));

        assertThat(held.total()).isEqualByComparingTo("4");
        assertThat(held.fromCarried()).isEqualByComparingTo("3");
        assertThat(balance.getPendingDays()).isEqualByComparingTo("4");
        assertThat(balance.availableOn(MARCH)).isEqualByComparingTo("11");

        balance.deduct(held);

        assertThat(balance.getPendingDays()).isEqualByComparingTo("0");
        assertThat(balance.getUsedDays()).isEqualByComparingTo("4");
        assertThat(balance.carriedRemaining()).isEqualByComparingTo("0");
        assertThat(balance.availableOn(APRIL)).isEqualByComparingTo("11");
    }

    @Test
    @DisplayName("Trả lại khôi phục đúng cả phần phép cũ")
    void releaseRestoresBothParts() {
        LeaveBalance balance = balance("12", "3");

        balance.release(balance.hold(days(MARCH, 5)));

        assertThat(balance.getPendingDays()).isEqualByComparingTo("0");
        assertThat(balance.carriedRemaining()).isEqualByComparingTo("3");
        assertThat(balance.entitledRemaining()).isEqualByComparingTo("12");
    }

    @Test
    @DisplayName("Đơn vắt qua ngày hết hạn: chỉ phần trước hạn được lấy phép cũ")
    void requestSpanningExpiry() {
        Allocation held = balance("12", "3").hold(days(EXPIRY, 3));

        assertThat(held.fromCarried()).isEqualByComparingTo("1");
    }

    @Test
    @DisplayName("Không đủ: báo số thiếu, không đổi quỹ; phép cũ không cứu được ngày sau hạn")
    void insufficient() {
        LeaveBalance balance = balance("2", "3");

        assertThat(balance.shortageFor(days(APRIL, 4))).isEqualByComparingTo("2");
        assertThat(balance.shortageFor(days(MARCH, 5))).isEqualByComparingTo("0");
        assertThatThrownBy(() -> balance.hold(days(APRIL, 4)))
                .isInstanceOfSatisfying(LeaveRuleException.class, e -> {
                    assertThat(e.code()).isEqualTo("LEAVE_BALANCE_INSUFFICIENT");
                    assertThat(e.getMessage()).contains("cần 4 ngày, còn thiếu 2 ngày");
                    assertThat(e.properties()).containsEntry("year", 2027);
                });
        assertThat(balance.getPendingDays()).isEqualByComparingTo("0");
    }

    @Test
    void halfDayMessageUsesComma() {
        LeaveDay half = new LeaveDay(APRIL, new BigDecimal("0.5"));

        assertThatThrownBy(() -> balance("0.0", "0").hold(List.of(half))).hasMessageContaining("thiếu 0,5 ngày");
    }

    @Test
    void cannotSettleMoreThanHeld() {
        LeaveBalance balance = balance("12", "0");
        Allocation held = balance.hold(days(MARCH, 1));
        balance.deduct(held);

        assertThatThrownBy(() -> balance.release(held)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsDaysOfAnotherYear() {
        assertThatThrownBy(() -> balance("12", "0").hold(days(LocalDate.of(2026, 12, 31), 1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Chuyển phép: chỉ phần được cấp còn dư, trừ phần đang giữ; gọi lại không chuyển lần hai")
    void carryOut() {
        LeaveBalance balance = balance("12", "3");
        balance.deduct(balance.hold(days(APRIL, 4)));
        Allocation pending = balance.hold(days(APRIL.plusDays(10), 2));

        assertThat(balance.carryOut()).isEqualByComparingTo("6");
        assertThat(balance.carryOut()).isEqualByComparingTo("0");
        assertThat(balance.availableOn(LocalDate.of(2027, 12, 31))).isEqualByComparingTo("0");

        balance.release(pending);

        assertThat(balance.carryOut()).isEqualByComparingTo("2");
        assertThat(balance.getCarriedOutDays()).isEqualByComparingTo("8");
    }

    @Test
    void receiveCarryRejectsNonPositive() {
        assertThatThrownBy(() -> balance("12", "0").receiveCarry(BigDecimal.ZERO, EXPIRY))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Phần đang giữ của đơn = HOLD − RELEASE − DEDUCT, bỏ qua biến động khác")
    void outstandingHold() {
        OffsetDateTime now = OffsetDateTime.parse("2027-01-05T08:00:00+07:00");
        Allocation four = new Allocation(new BigDecimal("4.0"), new BigDecimal("3.0"));
        LeaveBalanceTransaction hold = LeaveBalanceTransaction.ofRequest(1L, Type.HOLD, four, 9L, now);
        LeaveBalanceTransaction deduct = LeaveBalanceTransaction.ofRequest(1L, Type.DEDUCT, four, 9L, now);
        LeaveBalanceTransaction accrue = LeaveBalanceTransaction.of(1L, Type.ACCRUE, BigDecimal.TEN, null, now);

        assertThat(LeaveBalanceTransaction.outstandingHold(List.of(accrue, hold))).isEqualTo(four);
        assertThat(LeaveBalanceTransaction.outstandingHold(List.of(hold, deduct)).isEmpty()).isTrue();
    }
}
