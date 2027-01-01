package vn.sspack.hrm.leave.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.Period;
import java.time.YearMonth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Tham số chính sách phép năm (bảng {@code leave_policies}), có hiệu lực từ một năm. Các phép tính ở đây là hàm
 * thuần trên tham số, không đọc CSDL hay đồng hồ.
 */
@Entity
@Table(name = "leave_policies")
public class LeavePolicy {

    private static final BigDecimal TWO = BigDecimal.valueOf(2);
    private static final int MONTHS = 12;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "effective_from_year", nullable = false)
    private int effectiveFromYear;

    @Column(name = "base_days", nullable = false, precision = 4, scale = 1)
    private BigDecimal baseDays;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "seniority_step_years", nullable = false)
    private int seniorityStepYears;

    @Column(name = "seniority_bonus_days", nullable = false, precision = 4, scale = 1)
    private BigDecimal seniorityBonusDays;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "join_cutoff_day", nullable = false)
    private int joinCutoffDay;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "carry_expire_month", nullable = false)
    private int carryExpireMonth;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "carry_expire_day", nullable = false)
    private int carryExpireDay;

    protected LeavePolicy() {
    }

    static LeavePolicy of(String baseDays, int stepYears, String bonusDays, int joinCutoffDay, int expireMonth,
                          int expireDay) {
        LeavePolicy policy = new LeavePolicy();
        policy.baseDays = new BigDecimal(baseDays);
        policy.seniorityStepYears = stepYears;
        policy.seniorityBonusDays = new BigDecimal(bonusDays);
        policy.joinCutoffDay = joinCutoffDay;
        policy.carryExpireMonth = expireMonth;
        policy.carryExpireDay = expireDay;
        return policy;
    }

    /**
     * Số ngày phép được cấp cho cả năm {@code year}.
     *
     * <ul>
     *   <li>Vào làm từ năm trước: ngày cơ bản + thưởng thâm niên, mỗi {@code seniorityStepYears} năm tròn tính đến
     *       31/12 của năm đó.</li>
     *   <li>Vào làm trong năm: theo tỷ lệ số tháng còn lại; tháng vào làm tính đủ nếu vào từ ngày
     *       {@code joinCutoffDay} trở về trước; làm tròn đến 0,5 gần nhất.</li>
     *   <li>Chưa vào làm trong năm đó: 0.</li>
     * </ul>
     */
    public BigDecimal entitledDays(LocalDate hireDate, int year) {
        if (hireDate.getYear() > year) {
            return LeaveDayCalculator.ZERO;
        }
        if (hireDate.getYear() == year) {
            int months = MONTHS - hireDate.getMonthValue() + (hireDate.getDayOfMonth() <= joinCutoffDay ? 1 : 0);
            return roundToHalf(baseDays.multiply(BigDecimal.valueOf(months))
                    .divide(BigDecimal.valueOf(MONTHS), 6, RoundingMode.HALF_UP));
        }
        int fullYears = Period.between(hireDate, LocalDate.of(year, MONTHS, 31)).getYears();
        BigDecimal bonus = seniorityBonusDays.multiply(BigDecimal.valueOf(fullYears / seniorityStepYears));
        return roundToHalf(baseDays.add(bonus));
    }

    /** Ngày cuối cùng dùng được phép chuyển từ năm trước sang {@code year}. */
    public LocalDate carryExpireOn(int year) {
        YearMonth month = YearMonth.of(year, carryExpireMonth);
        return month.atDay(Math.min(carryExpireDay, month.lengthOfMonth()));
    }

    private static BigDecimal roundToHalf(BigDecimal value) {
        return value.multiply(TWO).setScale(0, RoundingMode.HALF_UP).divide(TWO, 1, RoundingMode.UNNECESSARY);
    }
}
