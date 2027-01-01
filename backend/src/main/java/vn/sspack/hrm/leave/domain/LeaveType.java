package vn.sspack.hrm.leave.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Loại nghỉ (LEV-01).
 *
 * <ul>
 *   <li>Mã 2–30 ký tự, không đổi sau khi tạo. Không có thao tác xóa, chỉ tắt.</li>
 *   <li>{@code deductBalance}: đơn loại này trừ vào quỹ phép năm (một quỹ chung, đứng tên loại ANNUAL).</li>
 *   <li>Loại đã có đơn không đổi được cờ trừ quỹ và cờ có lương, để bảng công và lương cũ không đổi nghĩa.</li>
 *   <li>ANNUAL luôn trừ quỹ và luôn bật.</li>
 * </ul>
 */
@Entity
@Table(name = "leave_types")
public class LeaveType {

    public static final String ANNUAL = "ANNUAL";

    private static final Pattern CODE_PATTERN = Pattern.compile("[A-Z][A-Z0-9_]{1,29}");
    private static final BigDecimal MAX_DAYS_LIMIT = new BigDecimal("999.5");
    private static final BigDecimal TWO = BigDecimal.valueOf(2);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    @Column(nullable = false, length = 30, updatable = false)
    private String code;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(name = "deduct_balance", nullable = false)
    private boolean deductBalance;

    @Column(name = "is_paid", nullable = false)
    private boolean paid;

    @Column(name = "max_days_per_request", precision = 5, scale = 1)
    private BigDecimal maxDaysPerRequest;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Version
    private int version;

    protected LeaveType() {
    }

    public static LeaveType create(Long companyId, String code, String name, boolean deductBalance, boolean paid,
                                   BigDecimal maxDaysPerRequest, OffsetDateTime now) {
        String normalized = code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
        if (!CODE_PATTERN.matcher(normalized).matches()) {
            throw LeaveRuleException.typeCodeInvalid();
        }
        LeaveType type = new LeaveType();
        type.companyId = Objects.requireNonNull(companyId);
        type.code = normalized;
        type.deductBalance = deductBalance;
        type.paid = paid;
        type.update(name, deductBalance, paid, maxDaysPerRequest, false, now);
        return type;
    }

    /** @param used đã có đơn nghỉ thuộc loại này */
    public void update(String newName, boolean newDeductBalance, boolean newPaid, BigDecimal newMaxDays,
                       boolean used, OffsetDateTime now) {
        if (isAnnual() && !newDeductBalance) {
            throw LeaveRuleException.annualTypeLocked();
        }
        if (used && (newDeductBalance != deductBalance || newPaid != paid)) {
            throw LeaveRuleException.typeFlagsLocked();
        }
        BigDecimal maxDays = halfStep(newMaxDays);
        name = Objects.requireNonNull(newName).trim();
        deductBalance = newDeductBalance;
        paid = newPaid;
        maxDaysPerRequest = maxDays;
        updatedAt = now;
    }

    public void setActive(boolean value, OffsetDateTime now) {
        if (isAnnual() && !value) {
            throw LeaveRuleException.annualTypeLocked();
        }
        active = value;
        updatedAt = now;
    }

    private boolean isAnnual() {
        return ANNUAL.equals(code);
    }

    private static BigDecimal halfStep(BigDecimal value) {
        if (value == null) {
            return null;
        }
        boolean multiple = value.multiply(TWO).stripTrailingZeros().scale() <= 0;
        if (value.signum() <= 0 || value.compareTo(MAX_DAYS_LIMIT) > 0 || !multiple) {
            throw LeaveRuleException.typeMaxDaysInvalid();
        }
        return value.setScale(1, RoundingMode.UNNECESSARY);
    }

    public Long getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public boolean isDeductBalance() {
        return deductBalance;
    }

    public boolean isPaid() {
        return paid;
    }

    public BigDecimal getMaxDaysPerRequest() {
        return maxDaysPerRequest;
    }

    public boolean isActive() {
        return active;
    }

    public int getVersion() {
        return version;
    }
}
