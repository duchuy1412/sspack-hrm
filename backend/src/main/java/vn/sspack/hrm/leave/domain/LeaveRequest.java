package vn.sspack.hrm.leave.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Đơn nghỉ (LEV-02, LEV-03).
 *
 * <ul>
 *   <li>Gửi là vào thẳng PENDING; kết quả cuối của luồng duyệt chuyển sang APPROVED hoặc REJECTED; người gửi chỉ
 *       rút được khi còn PENDING.</li>
 *   <li>{@code totalDays} chốt lúc gửi: đổi danh mục ngày lễ sau đó không tính lại.</li>
 *   <li>Hai đơn không được chung một NGÀY, kể cả một đơn buổi sáng và một đơn buổi chiều: ràng buộc
 *       {@code ex_leave_no_overlap} so theo cả ngày. Muốn nghỉ cả ngày thì gửi một đơn cả ngày.</li>
 * </ul>
 */
@Entity
@Table(name = "leave_requests")
public class LeaveRequest {

    /** Khai báo sau (vd nghỉ ốm đột xuất) được tối đa bấy nhiêu ngày trước hôm nay, để không sửa công của kỳ đã xa. */
    public static final int MAX_PAST_DAYS = 30;

    /** Một đơn dài tối đa bấy nhiêu ngày lịch: đủ cho thai sản, chặn khoảng ngày gõ nhầm năm. */
    public static final int MAX_SPAN_DAYS = 366;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    @Column(name = "employee_id", nullable = false, updatable = false)
    private Long employeeId;

    @Column(name = "leave_type_id", nullable = false, updatable = false)
    private Long leaveTypeId;

    @Column(name = "start_date", nullable = false, updatable = false)
    private LocalDate startDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "start_half", nullable = false, length = 10, updatable = false)
    private DayPart startHalf;

    @Column(name = "end_date", nullable = false, updatable = false)
    private LocalDate endDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "end_half", nullable = false, length = 10, updatable = false)
    private DayPart endHalf;

    @Column(name = "total_days", nullable = false, precision = 5, scale = 1, updatable = false)
    private BigDecimal totalDays;

    @Column(length = 1000, updatable = false)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private LeaveRequestStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Version
    private int version;

    protected LeaveRequest() {
    }

    /** Khoảng nghỉ người dùng chọn. */
    public record Period(LocalDate startDate, DayPart startHalf, LocalDate endDate, DayPart endHalf) {
    }

    /** Kiểm tra khoảng ngày trước khi tính từng ngày. */
    public static void checkPeriod(Period period, LocalDate hireDate, LocalDate today) {
        if (period.endDate().isBefore(period.startDate())) {
            throw LeaveRuleException.rangeInvalid();
        }
        if (ChronoUnit.DAYS.between(period.startDate(), period.endDate()) >= MAX_SPAN_DAYS) {
            throw LeaveRuleException.rangeTooLong(MAX_SPAN_DAYS);
        }
        if (period.startDate().isBefore(today.minusDays(MAX_PAST_DAYS))) {
            throw LeaveRuleException.tooFarInPast(MAX_PAST_DAYS);
        }
        if (period.startDate().isBefore(hireDate)) {
            throw LeaveRuleException.beforeHireDate();
        }
    }

    /** Loại nghỉ còn dùng được và số ngày không vượt giới hạn mỗi đơn. */
    public static void checkType(LeaveType type, BigDecimal totalDays) {
        if (!type.isActive()) {
            throw LeaveRuleException.typeInactive();
        }
        BigDecimal max = type.getMaxDaysPerRequest();
        if (max != null && totalDays.compareTo(max) > 0) {
            throw LeaveRuleException.tooManyDays(type.getName(), max);
        }
    }

    /** Gửi đơn; khoảng ngày đã qua {@link #checkPeriod}. */
    public static LeaveRequest submit(long companyId, long employeeId, LeaveType type, Period period,
                                      BigDecimal totalDays, String reason, OffsetDateTime now) {
        checkType(type, totalDays);
        if (totalDays.signum() <= 0) {
            throw LeaveRuleException.noWorkingDay();
        }
        LeaveRequest request = new LeaveRequest();
        request.companyId = companyId;
        request.employeeId = employeeId;
        request.leaveTypeId = type.getId();
        request.startDate = period.startDate();
        request.startHalf = period.startHalf();
        request.endDate = period.endDate();
        request.endHalf = period.endHalf();
        request.totalDays = totalDays;
        request.reason = reason == null || reason.isBlank() ? null : reason.trim();
        request.status = LeaveRequestStatus.PENDING;
        request.createdAt = now;
        request.updatedAt = now;
        return request;
    }

    /** Ghi kết quả cuối của luồng duyệt. */
    public void complete(boolean approved, OffsetDateTime now) {
        changeFromPending(approved ? LeaveRequestStatus.APPROVED : LeaveRequestStatus.REJECTED, now);
    }

    /** Người gửi rút đơn khi chưa duyệt xong. */
    public void cancel(OffsetDateTime now) {
        changeFromPending(LeaveRequestStatus.CANCELLED, now);
    }

    public void ensurePending() {
        if (status != LeaveRequestStatus.PENDING) {
            throw LeaveRuleException.notPending();
        }
    }

    private void changeFromPending(LeaveRequestStatus target, OffsetDateTime now) {
        ensurePending();
        status = target;
        updatedAt = now;
    }

    public Long getId() {
        return id;
    }

    public Long getEmployeeId() {
        return employeeId;
    }

    public Long getLeaveTypeId() {
        return leaveTypeId;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public DayPart getStartHalf() {
        return startHalf;
    }

    public LocalDate getEndDate() {
        return endDate;
    }

    public DayPart getEndHalf() {
        return endHalf;
    }

    public BigDecimal getTotalDays() {
        return totalDays;
    }

    public String getReason() {
        return reason;
    }

    public LeaveRequestStatus getStatus() {
        return status;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}
