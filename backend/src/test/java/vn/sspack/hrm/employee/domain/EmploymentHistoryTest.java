package vn.sspack.hrm.employee.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static vn.sspack.hrm.employee.domain.EmployeeTest.T0;
import static vn.sspack.hrm.employee.domain.EmployeeTest.T1;
import static vn.sspack.hrm.employee.domain.EmployeeTest.TODAY;
import static vn.sspack.hrm.employee.domain.EmployeeTest.codeOf;

import java.time.LocalDate;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;

import vn.sspack.hrm.employee.domain.EmploymentHistory.Event;

/** EMP-03: quy tắc ghi quá trình công tác và đổi phòng ban, chức danh hiện tại. */
class EmploymentHistoryTest {

    static final LocalDate HIRE = LocalDate.of(2021, 8, 15);

    static Employee employee(EmployeeStatus status) {
        Employee e = EmployeeTest.created(EmployeeStatus.ACTIVE);
        ReflectionTestUtils.setField(e, "id", 7L);
        ReflectionTestUtils.setField(e, "status", status);
        return e;
    }

    static Event event(EmploymentEventType type, LocalDate date, Long department, Long position) {
        return new Event(type, date, department, position, " QĐ-1 ", "  ");
    }

    static EmploymentHistory record(Event event) {
        return EmploymentHistory.record(employee(EmployeeStatus.ACTIVE), event, TODAY, 99L, T1);
    }

    @Test
    @DisplayName("Ghi được từ ngày vào làm đến hôm nay; chuỗi bỏ khoảng trắng thừa, rỗng thành null")
    void dateRange() {
        EmploymentHistory h = record(event(EmploymentEventType.TRANSFER, HIRE, 11L, null));
        assertThat(h.getEmployeeId()).isEqualTo(7L);
        assertThat(h.getDepartmentId()).isEqualTo(11L);
        assertThat(h.getPositionId()).isNull();
        assertThat(h.getDecisionNo()).isEqualTo("QĐ-1");
        assertThat(h.getNote()).isNull();
        assertThat(h.getCreatedAt()).isEqualTo(T1);
        assertThat(record(event(EmploymentEventType.SALARY_CHANGE, TODAY, null, null)).getEffectiveDate())
                .isEqualTo(TODAY);

        assertThat(codeOf(() -> record(event(EmploymentEventType.TRANSFER, HIRE.minusDays(1), 11L, null))))
                .isEqualTo("EMPLOYMENT_HISTORY_BEFORE_HIRE");
        assertThat(codeOf(() -> record(event(EmploymentEventType.TRANSFER, TODAY.plusDays(1), 11L, null))))
                .isEqualTo("EMPLOYMENT_HISTORY_DATE_IN_FUTURE");
    }

    @Test
    @DisplayName("Mỗi loại chỉ nhận đúng trường của nó")
    void fieldsPerType() {
        EmploymentHistory both = record(event(EmploymentEventType.PROMOTION, TODAY, 11L, 21L));
        assertThat(both.getDepartmentId()).isEqualTo(11L);
        assertThat(both.getPositionId()).isEqualTo(21L);

        assertThat(codeOf(() -> record(event(EmploymentEventType.TRANSFER, TODAY, null, null))))
                .isEqualTo("EMPLOYMENT_HISTORY_DEPARTMENT_REQUIRED");
        assertThat(codeOf(() -> record(event(EmploymentEventType.PROMOTION, TODAY, 11L, null))))
                .isEqualTo("EMPLOYMENT_HISTORY_POSITION_REQUIRED");
        assertThat(codeOf(() -> record(event(EmploymentEventType.TRANSFER, TODAY, 11L, 21L))))
                .isEqualTo("EMPLOYMENT_HISTORY_FIELDS_NOT_ALLOWED");
        assertThat(codeOf(() -> record(event(EmploymentEventType.SALARY_CHANGE, TODAY, 11L, null))))
                .isEqualTo("EMPLOYMENT_HISTORY_FIELDS_NOT_ALLOWED");
        assertThat(codeOf(() -> record(event(EmploymentEventType.SALARY_CHANGE, TODAY, null, 21L))))
                .isEqualTo("EMPLOYMENT_HISTORY_FIELDS_NOT_ALLOWED");
    }

    @ParameterizedTest
    @EnumSource(value = EmploymentEventType.class, names = {"HIRE", "RESIGN", "TERMINATE"})
    @DisplayName("Vào làm, nghỉ việc do chức năng khác ghi")
    void systemTypes(EmploymentEventType type) {
        assertThat(codeOf(() -> record(event(type, TODAY, null, null))))
                .isEqualTo("EMPLOYMENT_HISTORY_TYPE_NOT_ALLOWED");
    }

    @Test
    @DisplayName("Nhân viên đã nghỉ việc: không ghi thêm")
    void leftEmployee() {
        assertThat(codeOf(() -> EmploymentHistory.record(employee(EmployeeStatus.RESIGNED),
                event(EmploymentEventType.SALARY_CHANGE, TODAY, null, null), TODAY, 1L, T1)))
                .isEqualTo("EMPLOYMENT_HISTORY_EMPLOYEE_LEFT");
    }

    @Test
    @DisplayName("Vào làm lấy phòng ban, chức danh của hồ sơ; sửa hồ sơ trước ngày vào làm thì hiệu lực ngày vào làm")
    void systemEntries() {
        Employee e = employee(EmployeeStatus.ACTIVE);
        EmploymentHistory hire = EmploymentHistory.hire(e, 99L, T0);
        assertThat(hire.getType()).isEqualTo(EmploymentEventType.HIRE);
        assertThat(hire.getEffectiveDate()).isEqualTo(HIRE);
        assertThat(hire.getDepartmentId()).isEqualTo(10L);
        assertThat(hire.getPositionId()).isEqualTo(20L);

        EmploymentHistory moved = EmploymentHistory.profileEdit(e, true, false, TODAY, 99L, T1);
        assertThat(moved.getType()).isEqualTo(EmploymentEventType.TRANSFER);
        assertThat(moved.getEffectiveDate()).isEqualTo(TODAY);
        assertThat(moved.getPositionId()).isNull();
        assertThat(moved.getNote()).isEqualTo(EmploymentHistory.PROFILE_EDIT_NOTE);

        EmploymentHistory appointed = EmploymentHistory.profileEdit(e, false, true, HIRE.minusDays(3), 99L, T1);
        assertThat(appointed.getType()).isEqualTo(EmploymentEventType.PROMOTION);
        assertThat(appointed.getEffectiveDate()).isEqualTo(HIRE);
        assertThat(appointed.getDepartmentId()).isNull();
    }

    @Test
    @DisplayName("Đổi phòng ban, chức danh: giá trị cũ thì không đổi gì; đã ngừng hoạt động thì không gán mới")
    void reassign() {
        Employee e = employee(EmployeeStatus.ACTIVE);
        assertThat(e.moveTo(10, false, 5L, T1)).isFalse();
        assertThat(e.appointTo(20, false, 5L, T1)).isFalse();
        assertThat(e.getUpdatedAt()).isEqualTo(T0);
        assertThat(codeOf(() -> e.moveTo(11, false, 5L, T1))).isEqualTo("EMPLOYEE_DEPARTMENT_INACTIVE");
        assertThat(codeOf(() -> e.appointTo(21, false, 5L, T1))).isEqualTo("EMPLOYEE_POSITION_INACTIVE");

        assertThat(e.moveTo(11, true, 5L, T1)).isTrue();
        assertThat(e.appointTo(21, true, 5L, T1)).isTrue();
        assertThat(e.getDepartmentId()).isEqualTo(11L);
        assertThat(e.getPositionId()).isEqualTo(21L);
        assertThat(e.getUpdatedAt()).isEqualTo(T1);
    }
}
