package vn.sspack.hrm.employee.domain;

import java.time.LocalDate;
import java.time.Period;

/**
 * Nhóm thâm niên (DSH-02) theo số năm tròn từ ngày vào làm đến ngày thống kê; cận dưới tính vào nhóm. Ngày vào
 * làm là bắt buộc nên không có nhóm thiếu thông tin.
 */
public enum TenureBand {
    UNDER_1_YEAR,
    FROM_1_TO_3_YEARS,
    FROM_3_TO_5_YEARS,
    FROM_5_TO_10_YEARS,
    FROM_10_YEARS;

    public static TenureBand of(LocalDate hireDate, LocalDate asOf) {
        int years = Period.between(hireDate, asOf).getYears();
        if (years < 1) {
            return UNDER_1_YEAR;
        }
        if (years < 3) {
            return FROM_1_TO_3_YEARS;
        }
        if (years < 5) {
            return FROM_3_TO_5_YEARS;
        }
        return years < 10 ? FROM_5_TO_10_YEARS : FROM_10_YEARS;
    }
}
