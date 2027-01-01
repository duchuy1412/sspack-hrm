package vn.sspack.hrm.leave.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Quỹ phép của một nhân viên trong một năm. Quỹ gồm hai phần: phép được cấp trong năm, và phép năm cũ chuyển
 * sang chỉ dùng được cho ngày nghỉ đến hết {@code carryExpireOn}. Ngày nghỉ trước hạn lấy phép cũ trước.
 *
 * <p>{@code usedDays}, {@code pendingDays} là tổng của cả hai phần; {@code carriedUsedDays},
 * {@code carriedPendingDays} là phần lấy từ phép cũ. Không phần nào được âm.
 *
 * <p>Việc hết hạn xét theo NGÀY NGHỈ, không theo ngày duyệt: đơn nghỉ 30/03 duyệt ngày 05/04 vẫn dùng phép cũ.
 */
@Entity
@Table(name = "leave_balances")
public class LeaveBalance {

    private static final BigDecimal ZERO = LeaveDayCalculator.ZERO;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "employee_id", nullable = false, updatable = false)
    private Long employeeId;

    @Column(name = "leave_type_id", nullable = false, updatable = false)
    private Long leaveTypeId;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "year", nullable = false, updatable = false)
    private int balanceYear;

    @Column(name = "entitled_days", nullable = false, precision = 5, scale = 1)
    private BigDecimal entitledDays = ZERO;

    @Column(name = "carried_days", nullable = false, precision = 5, scale = 1)
    private BigDecimal carriedDays = ZERO;

    @Column(name = "carry_expire_on")
    private LocalDate carryExpireOn;

    @Column(name = "used_days", nullable = false, precision = 5, scale = 1)
    private BigDecimal usedDays = ZERO;

    @Column(name = "pending_days", nullable = false, precision = 5, scale = 1)
    private BigDecimal pendingDays = ZERO;

    @Column(name = "carried_used_days", nullable = false, precision = 5, scale = 1)
    private BigDecimal carriedUsedDays = ZERO;

    @Column(name = "carried_pending_days", nullable = false, precision = 5, scale = 1)
    private BigDecimal carriedPendingDays = ZERO;

    @Column(name = "carried_out_days", nullable = false, precision = 5, scale = 1)
    private BigDecimal carriedOutDays = ZERO;

    @Version
    private int version;

    protected LeaveBalance() {
    }

    /** Số ngày của một đơn trong quỹ này; {@code fromCarried} là phần lấy từ phép năm cũ. */
    public record Allocation(BigDecimal total, BigDecimal fromCarried) {

        public static final Allocation NONE = new Allocation(LeaveDayCalculator.ZERO, LeaveDayCalculator.ZERO);

        public boolean isEmpty() {
            return total.signum() == 0;
        }

        Allocation plus(Allocation other) {
            return new Allocation(total.add(other.total), fromCarried.add(other.fromCarried));
        }

        Allocation minus(Allocation other) {
            return new Allocation(total.subtract(other.total), fromCarried.subtract(other.fromCarried));
        }
    }

    public static LeaveBalance open(Long employeeId, Long leaveTypeId, int year, BigDecimal entitledDays) {
        LeaveBalance balance = new LeaveBalance();
        balance.employeeId = employeeId;
        balance.leaveTypeId = leaveTypeId;
        balance.balanceYear = year;
        balance.entitledDays = entitledDays;
        return balance;
    }

    // ================================================================= khả dụng

    /** Số ngày còn dùng được cho một ngày nghỉ vào {@code date}. */
    public BigDecimal availableOn(LocalDate date) {
        return carryUsableOn(date) ? entitledRemaining().add(carriedRemaining()) : entitledRemaining();
    }

    /** Số ngày còn thiếu nếu xin nghỉ {@code days}; 0 nếu đủ. */
    public BigDecimal shortageFor(Collection<LeaveDay> days) {
        Allocation allocation = allocate(days);
        BigDecimal fromEntitled = allocation.total().subtract(allocation.fromCarried());
        return fromEntitled.subtract(entitledRemaining()).max(ZERO);
    }

    /** Phép cũ chưa dùng và chưa bị giữ (kể cả khi đã hết hạn). */
    public BigDecimal carriedRemaining() {
        return carriedDays.subtract(carriedUsedDays).subtract(carriedPendingDays);
    }

    /** Phép được cấp trong năm chưa dùng, chưa bị giữ, chưa chuyển sang năm sau. */
    public BigDecimal entitledRemaining() {
        return entitledDays.subtract(carriedOutDays)
                .subtract(usedDays.subtract(carriedUsedDays))
                .subtract(pendingDays.subtract(carriedPendingDays));
    }

    // ================================================================= biến động

    /** Giữ tạm khi đơn chờ duyệt. Không đủ thì báo lỗi và không đổi gì. */
    public Allocation hold(Collection<LeaveDay> days) {
        Allocation allocation = allocate(days);
        BigDecimal shortage = shortageFor(days);
        if (shortage.signum() > 0) {
            throw LeaveRuleException.insufficient(balanceYear, allocation.total(), shortage);
        }
        pendingDays = pendingDays.add(allocation.total());
        carriedPendingDays = carriedPendingDays.add(allocation.fromCarried());
        return allocation;
    }

    /** Trả lại phần đang giữ (đơn bị từ chối hoặc hủy khi chưa duyệt). */
    public void release(Allocation held) {
        takeFromPending(held);
    }

    /** Chuyển phần đang giữ thành đã dùng (đơn được duyệt cấp cuối). */
    public void deduct(Allocation held) {
        takeFromPending(held);
        usedDays = usedDays.add(held.total());
        carriedUsedDays = carriedUsedDays.add(held.fromCarried());
    }

    // ================================================================= chốt năm

    /**
     * Chuyển hết phép được cấp còn dư sang năm sau và trả về số ngày đã chuyển. Phần đã chuyển không còn dùng
     * được ở năm này, nên gọi lại chỉ chuyển phần mới phát sinh (vd đơn cũ bị từ chối sau khi chốt).
     */
    public BigDecimal carryOut() {
        BigDecimal leftover = entitledRemaining();
        carriedOutDays = carriedOutDays.add(leftover);
        return leftover;
    }

    public void receiveCarry(BigDecimal days, LocalDate expireOn) {
        if (days.signum() <= 0) {
            throw new IllegalArgumentException("Số ngày chuyển phải lớn hơn 0");
        }
        carriedDays = carriedDays.add(days);
        carryExpireOn = expireOn;
    }

    // ================================================================= nội bộ

    private Allocation allocate(Collection<LeaveDay> days) {
        BigDecimal total = ZERO;
        BigDecimal carryEligible = ZERO;
        for (LeaveDay day : days) {
            if (day.date().getYear() != balanceYear) {
                throw new IllegalArgumentException("Ngày nghỉ " + day.date() + " không thuộc quỹ năm " + balanceYear);
            }
            total = total.add(day.amount());
            if (carryUsableOn(day.date())) {
                carryEligible = carryEligible.add(day.amount());
            }
        }
        return new Allocation(total, carryEligible.min(carriedRemaining()));
    }

    private boolean carryUsableOn(LocalDate date) {
        return carryExpireOn != null && !date.isAfter(carryExpireOn);
    }

    private void takeFromPending(Allocation held) {
        BigDecimal pending = pendingDays.subtract(held.total());
        BigDecimal carriedPending = carriedPendingDays.subtract(held.fromCarried());
        if (pending.signum() < 0 || carriedPending.signum() < 0) {
            throw new IllegalStateException("Số ngày đang giữ của quỹ " + id + " nhỏ hơn số ngày của đơn");
        }
        pendingDays = pending;
        carriedPendingDays = carriedPending;
    }

    public Long getId() {
        return id;
    }

    public Long getEmployeeId() {
        return employeeId;
    }

    public int getBalanceYear() {
        return balanceYear;
    }

    public BigDecimal getEntitledDays() {
        return entitledDays;
    }

    public BigDecimal getCarriedDays() {
        return carriedDays;
    }

    public LocalDate getCarryExpireOn() {
        return carryExpireOn;
    }

    public BigDecimal getUsedDays() {
        return usedDays;
    }

    public BigDecimal getPendingDays() {
        return pendingDays;
    }

    public BigDecimal getCarriedOutDays() {
        return carriedOutDays;
    }
}
