package vn.sspack.hrm.leave.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Một ngày làm việc được nghỉ: 1 hoặc 0,5 ngày. */
public record LeaveDay(LocalDate date, BigDecimal amount) {
}
