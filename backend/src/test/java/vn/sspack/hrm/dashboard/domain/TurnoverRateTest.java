package vn.sspack.hrm.dashboard.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TurnoverRateTest {

    @Test
    @DisplayName("Số nghỉ / trung bình đầu kỳ và cuối kỳ × 100, làm tròn nửa lên 1 chữ số")
    void rate() {
        assertThat(TurnoverRate.of(1, 27, 26)).isEqualTo(new BigDecimal("3.8"));
        assertThat(TurnoverRate.of(1, 400, 400)).isEqualTo(new BigDecimal("0.3"));
        assertThat(TurnoverRate.of(0, 10, 12)).isEqualTo(new BigDecimal("0.0"));
        assertThat(TurnoverRate.of(3, 3, 0)).isEqualTo(new BigDecimal("200.0"));
    }

    @Test
    @DisplayName("Mẫu số 0: null, kể cả khi có người vào và nghỉ trong cùng tháng")
    void noBase() {
        assertThat(TurnoverRate.of(0, 0, 0)).isNull();
        assertThat(TurnoverRate.of(1, 0, 0)).isNull();
    }
}
