package vn.sspack.hrm.dashboard.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Tỷ lệ nghỉ việc của một tháng (DSH-01), đơn vị %:
 * {@code số nghỉ trong tháng / trung bình(đầu kỳ, cuối kỳ) × 100}, làm tròn nửa lên 1 chữ số thập phân.
 */
public final class TurnoverRate {

    private static final BigDecimal PERCENT_TIMES_TWO = BigDecimal.valueOf(200);

    private TurnoverRate() {
    }

    /** Null khi trung bình đầu kỳ và cuối kỳ bằng 0: không có cơ sở để tính, khác với tỷ lệ 0%. */
    public static BigDecimal of(long leavers, long opening, long closing) {
        long sum = opening + closing;
        if (sum == 0) {
            return null;
        }
        return BigDecimal.valueOf(leavers).multiply(PERCENT_TIMES_TWO)
                .divide(BigDecimal.valueOf(sum), 1, RoundingMode.HALF_UP);
    }
}
