package vn.sspack.hrm.leave.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import vn.sspack.hrm.leave.domain.LeaveRequest.Period;
import vn.sspack.hrm.shared.error.ApiException;

class LeaveRequestTest {

    static final OffsetDateTime NOW = OffsetDateTime.parse("2026-03-02T09:00:00+07:00");
    static final LocalDate TODAY = NOW.toLocalDate();
    static final LocalDate HIRED = LocalDate.of(2020, 1, 1);

    @Test
    @DisplayName("Khai sau: đúng 30 ngày trước được, 31 ngày trước thì không")
    void pastLimit() {
        assertThatCode(() -> LeaveRequest.checkPeriod(day(TODAY.minusDays(30)), HIRED, TODAY))
                .doesNotThrowAnyException();
        assertCode("LEAVE_TOO_FAR_IN_PAST",
                () -> LeaveRequest.checkPeriod(day(TODAY.minusDays(31)), HIRED, TODAY));
    }

    @Test
    void periodLimits() {
        assertThatCode(() -> LeaveRequest.checkPeriod(period(TODAY, TODAY.plusDays(365)), HIRED, TODAY))
                .doesNotThrowAnyException();
        assertCode("LEAVE_RANGE_TOO_LONG",
                () -> LeaveRequest.checkPeriod(period(TODAY, TODAY.plusDays(366)), HIRED, TODAY));
        assertCode("LEAVE_RANGE_INVALID",
                () -> LeaveRequest.checkPeriod(period(TODAY, TODAY.minusDays(1)), HIRED, TODAY));
        assertCode("LEAVE_BEFORE_HIRE_DATE", () -> LeaveRequest.checkPeriod(day(TODAY), TODAY.plusDays(1), TODAY));
    }

    @Test
    @DisplayName("Giới hạn mỗi đơn: bằng mức tối đa được, hơn thì không; loại tắt không dùng được")
    void typeLimits() {
        LeaveType type = type("2.0");
        assertThatCode(() -> LeaveRequest.checkType(type, new BigDecimal("2.0"))).doesNotThrowAnyException();
        assertCode("LEAVE_MAX_DAYS_EXCEEDED", () -> LeaveRequest.checkType(type, new BigDecimal("2.5")));
        type.setActive(false, NOW);
        assertCode("LEAVE_TYPE_INACTIVE", () -> LeaveRequest.checkType(type, BigDecimal.ONE));
    }

    @Test
    void submitNeedsWorkingDayAndTrimsReason() {
        assertCode("LEAVE_NO_WORKING_DAY", () -> submit("0.0", null));
        LeaveRequest request = submit("1.0", "  Việc nhà ");
        assertThat(request.getReason()).isEqualTo("Việc nhà");
        assertThat(request.getStatus()).isEqualTo(LeaveRequestStatus.PENDING);
        assertThat(submit("1.0", "  ").getReason()).isNull();
    }

    @Test
    @DisplayName("Chỉ đơn đang chờ mới có kết quả hoặc rút được")
    void transitions() {
        LeaveRequest approved = submit("1.0", null);
        approved.complete(true, NOW);
        assertThat(approved.getStatus()).isEqualTo(LeaveRequestStatus.APPROVED);
        assertCode("LEAVE_REQUEST_NOT_PENDING", () -> approved.cancel(NOW));

        LeaveRequest rejected = submit("1.0", null);
        rejected.complete(false, NOW);
        assertThat(rejected.getStatus()).isEqualTo(LeaveRequestStatus.REJECTED);
        assertCode("LEAVE_REQUEST_NOT_PENDING", () -> rejected.complete(true, NOW));

        LeaveRequest cancelled = submit("1.0", null);
        cancelled.cancel(NOW);
        assertThat(cancelled.getStatus()).isEqualTo(LeaveRequestStatus.CANCELLED);
    }

    private static LeaveRequest submit(String totalDays, String reason) {
        return LeaveRequest.submit(1, 2, type(null), day(TODAY), new BigDecimal(totalDays), reason, NOW);
    }

    private static LeaveType type(String maxDays) {
        return LeaveType.create(1L, "WEDDING", "Cưới", false, true, maxDays == null ? null : new BigDecimal(maxDays),
                NOW);
    }

    private static Period day(LocalDate date) {
        return period(date, date);
    }

    private static Period period(LocalDate start, LocalDate end) {
        return new Period(start, DayPart.FULL, end, DayPart.FULL);
    }

    private static void assertCode(String code, ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.code()).isEqualTo(code));
    }
}
