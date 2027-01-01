package vn.sspack.hrm.leave.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Collection;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import vn.sspack.hrm.leave.domain.LeaveBalance.Allocation;

/**
 * Một dòng biến động quỹ phép, chỉ thêm, không sửa. Số ngày luôn dương, riêng {@code CARRY_OVER} âm ở quỹ năm cũ
 * và dương ở quỹ năm mới.
 */
@Entity
@Table(name = "leave_balance_transactions")
public class LeaveBalanceTransaction {

    public enum Type { ACCRUE, CARRY_OVER, EXPIRE, HOLD, RELEASE, DEDUCT, ADJUST }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "leave_balance_id", nullable = false, updatable = false)
    private Long balanceId;

    @Enumerated(EnumType.STRING)
    @Column(name = "txn_type", nullable = false, length = 20, updatable = false)
    private Type type;

    @Column(nullable = false, precision = 5, scale = 1, updatable = false)
    private BigDecimal days;

    @Column(name = "carried_days", nullable = false, precision = 5, scale = 1, updatable = false)
    private BigDecimal carriedDays;

    @Column(name = "leave_request_id", updatable = false)
    private Long leaveRequestId;

    @Column(length = 500, updatable = false)
    private String note;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected LeaveBalanceTransaction() {
    }

    /** Biến động không gắn đơn nghỉ: cấp phép, chuyển phép. */
    public static LeaveBalanceTransaction of(Long balanceId, Type type, BigDecimal days, String note,
                                             OffsetDateTime now) {
        LeaveBalanceTransaction txn = new LeaveBalanceTransaction();
        txn.balanceId = balanceId;
        txn.type = type;
        txn.days = days;
        txn.carriedDays = LeaveDayCalculator.ZERO;
        txn.note = note;
        txn.createdAt = now;
        return txn;
    }

    /** Biến động của một đơn nghỉ: giữ, trả, trừ. */
    public static LeaveBalanceTransaction ofRequest(Long balanceId, Type type, Allocation allocation,
                                                    Long leaveRequestId, OffsetDateTime now) {
        LeaveBalanceTransaction txn = of(balanceId, type, allocation.total(), null, now);
        txn.carriedDays = allocation.fromCarried();
        txn.leaveRequestId = leaveRequestId;
        return txn;
    }

    /** Phần còn đang giữ của một đơn trong một quỹ: tổng HOLD trừ RELEASE và DEDUCT. */
    public static Allocation outstandingHold(Collection<LeaveBalanceTransaction> transactions) {
        Allocation result = Allocation.NONE;
        for (LeaveBalanceTransaction txn : transactions) {
            Allocation amount = new Allocation(txn.days, txn.carriedDays);
            result = switch (txn.type) {
                case HOLD -> result.plus(amount);
                case RELEASE, DEDUCT -> result.minus(amount);
                case ACCRUE, CARRY_OVER, EXPIRE, ADJUST -> result;
            };
        }
        return result;
    }
}
