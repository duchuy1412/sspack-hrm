package vn.sspack.hrm.employee.domain;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

/**
 * Một sự kiện trong quá trình công tác (EMP-03).
 *
 * <p>Quy tắc:
 * <ul>
 *   <li>Chỉ thêm dòng, không sửa, không xóa (CSDL chặn bằng trigger). Ghi sai thì thêm dòng mới kèm ghi chú.</li>
 *   <li>Điều chuyển bắt buộc phòng ban mới; bổ nhiệm bắt buộc chức danh mới, có thể kèm phòng ban; điều chỉnh
 *       lương không kèm gì. {@code departmentId}, {@code positionId} null nghĩa là sự kiện không đổi thứ đó.</li>
 *   <li>Ngày hiệu lực từ ngày vào làm đến hôm nay. Ngày tương lai chưa nhận vì chưa có job áp dụng.</li>
 *   <li>Không lưu số tiền: lương chỉ có một nguồn là hợp đồng (EMP-02).</li>
 * </ul>
 */
@Entity
@Immutable
@Table(name = "employment_histories")
public class EmploymentHistory {

    static final String PROFILE_EDIT_NOTE = "Cập nhật trực tiếp trong hồ sơ";

    /** Nội dung sự kiện do HR nhập. Chuỗi rỗng coi như không có. */
    public record Event(EmploymentEventType type, LocalDate effectiveDate, Long departmentId, Long positionId,
                        String decisionNo, String note) {
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "employee_id", nullable = false)
    private Long employeeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 20)
    private EmploymentEventType type;

    @Column(name = "effective_date", nullable = false)
    private LocalDate effectiveDate;

    @Column(name = "department_id")
    private Long departmentId;

    @Column(name = "position_id")
    private Long positionId;

    @Column(length = 1000)
    private String note;

    @Column(name = "decision_no", length = 50)
    private String decisionNo;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "created_by")
    private Long createdBy;

    protected EmploymentHistory() {
    }

    private EmploymentHistory(Employee employee, Event event, Long actorUserId, OffsetDateTime now) {
        employeeId = Objects.requireNonNull(employee.getId(), "Hồ sơ phải được lưu trước");
        type = event.type();
        effectiveDate = event.effectiveDate();
        departmentId = event.departmentId();
        positionId = event.positionId();
        decisionNo = blankToNull(event.decisionNo());
        note = blankToNull(event.note());
        createdBy = actorUserId;
        createdAt = now;
    }

    /** Sự kiện HR ghi nhận. */
    public static EmploymentHistory record(Employee employee, Event event, LocalDate today, Long actorUserId,
                                           OffsetDateTime now) {
        if (employee.getStatus().isLeft()) {
            throw EmploymentHistoryRuleException.employeeLeft();
        }
        if (!EmploymentEventType.RECORDABLE.contains(event.type())) {
            throw EmploymentHistoryRuleException.typeNotAllowed();
        }
        boolean department = event.departmentId() != null;
        boolean position = event.positionId() != null;
        if (event.type() == EmploymentEventType.TRANSFER && !department) {
            throw EmploymentHistoryRuleException.departmentRequired();
        }
        if (event.type() == EmploymentEventType.PROMOTION && !position) {
            throw EmploymentHistoryRuleException.positionRequired();
        }
        if (event.type() == EmploymentEventType.TRANSFER && position
                || event.type() == EmploymentEventType.SALARY_CHANGE && (department || position)) {
            throw EmploymentHistoryRuleException.fieldsNotAllowed();
        }
        LocalDate date = Objects.requireNonNull(event.effectiveDate(), "effectiveDate");
        if (date.isAfter(today)) {
            throw EmploymentHistoryRuleException.inFuture();
        }
        if (date.isBefore(employee.getHireDate())) {
            throw EmploymentHistoryRuleException.beforeHire();
        }
        return new EmploymentHistory(employee, event, actorUserId, now);
    }

    /** Dòng vào làm của hồ sơ vừa tạo. */
    public static EmploymentHistory hire(Employee employee, Long actorUserId, OffsetDateTime now) {
        return new EmploymentHistory(employee, new Event(EmploymentEventType.HIRE, employee.getHireDate(),
                employee.getDepartmentId(), employee.getPositionId(), null, null), actorUserId, now);
    }

    /**
     * Dòng sinh ra khi sửa thẳng phòng ban hoặc chức danh trong hồ sơ, hiệu lực hôm nay (hoặc ngày vào làm nếu
     * chưa tới ngày đó). Đổi chức danh ghi là bổ nhiệm, kèm phòng ban nếu cả hai cùng đổi.
     */
    public static EmploymentHistory profileEdit(Employee employee, boolean departmentChanged,
                                                boolean positionChanged, LocalDate today, Long actorUserId,
                                                OffsetDateTime now) {
        LocalDate date = employee.getHireDate().isAfter(today) ? employee.getHireDate() : today;
        return new EmploymentHistory(employee, new Event(
                positionChanged ? EmploymentEventType.PROMOTION : EmploymentEventType.TRANSFER, date,
                departmentChanged ? employee.getDepartmentId() : null,
                positionChanged ? employee.getPositionId() : null, null, PROFILE_EDIT_NOTE), actorUserId, now);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public Long getId() {
        return id;
    }

    public Long getEmployeeId() {
        return employeeId;
    }

    public EmploymentEventType getType() {
        return type;
    }

    public LocalDate getEffectiveDate() {
        return effectiveDate;
    }

    public Long getDepartmentId() {
        return departmentId;
    }

    public Long getPositionId() {
        return positionId;
    }

    public String getNote() {
        return note;
    }

    public String getDecisionNo() {
        return decisionNo;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}
