package vn.sspack.hrm.employee.domain;

import java.time.LocalDate;
import java.time.Period;

/** Nhóm tuổi (DSH-02) theo tuổi tròn tại ngày thống kê; cận dưới tính vào nhóm. */
public enum AgeBand {
    UNDER_25,
    FROM_25_TO_34,
    FROM_35_TO_44,
    FROM_45_TO_54,
    FROM_55,
    /** Hồ sơ chưa có ngày sinh. */
    UNKNOWN;

    public static AgeBand of(LocalDate dateOfBirth, LocalDate asOf) {
        if (dateOfBirth == null) {
            return UNKNOWN;
        }
        int age = Period.between(dateOfBirth, asOf).getYears();
        if (age < 25) {
            return UNDER_25;
        }
        if (age < 35) {
            return FROM_25_TO_34;
        }
        if (age < 45) {
            return FROM_35_TO_44;
        }
        return age < 55 ? FROM_45_TO_54 : FROM_55;
    }
}
