package vn.sspack.hrm.leave.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LeavePolicyTest {

    private static final LeavePolicy POLICY = LeavePolicy.of("12", 5, "1", 15, 3, 31);

    @ParameterizedTest(name = "vào làm {0}, năm {1}: {2}")
    @CsvSource({
            // thâm niên tròn năm tính đến 31/12
            "2024-06-01,2026,12.0",
            "2022-01-01,2026,12.0",
            "2021-12-31,2026,13.0",
            "2021-08-15,2026,13.0",
            "2016-12-31,2026,14.0",
            "2012-06-01,2026,14.0",
            "2012-06-01,2027,15.0",
            // vào làm trong năm: đến hết ngày 15 thì tháng đó tính đủ
            "2026-01-01,2026,12.0",
            "2026-01-15,2026,12.0",
            "2026-01-16,2026,11.0",
            "2026-07-15,2026,6.0",
            "2026-07-16,2026,5.0",
            "2026-12-15,2026,1.0",
            "2026-12-16,2026,0.0",
            // chưa vào làm
            "2027-01-01,2026,0.0",
    })
    void entitledDays(LocalDate hireDate, int year, BigDecimal expected) {
        BigDecimal days = POLICY.entitledDays(hireDate, year);

        assertThat(days).isEqualByComparingTo(expected);
        assertThat(days.scale()).isEqualTo(1);
    }

    @ParameterizedTest(name = "14 ngày/năm, vào {0}: {1}")
    @CsvSource({
            // 14 × 11/12 = 12,83 → 13; 14 × 10/12 = 11,67 → 11,5; 14 × 1/12 = 1,17 → 1; 14 × 9/12 = 10,5
            "2026-02-01,13.0",
            "2026-03-01,11.5",
            "2026-12-01,1.0",
            "2026-04-01,10.5",
    })
    @DisplayName("Tỷ lệ được làm tròn đến 0,5 gần nhất")
    void roundsToHalf(LocalDate hireDate, BigDecimal expected) {
        assertThat(LeavePolicy.of("14", 5, "1", 15, 3, 31).entitledDays(hireDate, 2026))
                .isEqualByComparingTo(expected);
    }

    @Test
    void parametersAreNotHardcoded() {
        LeavePolicy generous = LeavePolicy.of("15", 3, "1.5", 10, 6, 30);

        assertThat(generous.entitledDays(LocalDate.of(2020, 1, 1), 2026)).isEqualByComparingTo("18");
        assertThat(generous.entitledDays(LocalDate.of(2026, 12, 11), 2026)).isEqualByComparingTo("0");
        assertThat(generous.carryExpireOn(2026)).isEqualTo("2026-06-30");
    }

    @Test
    @DisplayName("Hạn phép cũ: 31/03; ngày vượt quá cuối tháng thì lấy ngày cuối tháng")
    void carryExpiry() {
        assertThat(POLICY.carryExpireOn(2027)).isEqualTo("2027-03-31");
        assertThat(LeavePolicy.of("12", 5, "1", 15, 2, 31).carryExpireOn(2028)).isEqualTo("2028-02-29");
    }
}
