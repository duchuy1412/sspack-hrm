package vn.sspack.hrm.employee.domain;

import java.util.Set;

/** Loại sự kiện trong quá trình công tác (EMP-03). */
public enum EmploymentEventType {
    /** Vào làm: hệ thống ghi khi tạo hồ sơ. */
    HIRE,
    /** Điều chuyển phòng ban. */
    TRANSFER,
    /** Bổ nhiệm chức danh, có thể kèm phòng ban mới. */
    PROMOTION,
    /** Tăng hoặc điều chỉnh lương; chỉ ghi sự kiện, số tiền ở hợp đồng. */
    SALARY_CHANGE,
    /** Nghỉ việc, chấm dứt: do chức năng nghỉ việc ghi (EMP-06). */
    RESIGN,
    TERMINATE;

    /** Loại HR ghi được trực tiếp. */
    public static final Set<EmploymentEventType> RECORDABLE = Set.of(TRANSFER, PROMOTION, SALARY_CHANGE);
}
