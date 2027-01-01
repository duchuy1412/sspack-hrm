package vn.sspack.hrm.employee.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.Objects;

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
 * Hợp đồng lao động (EMP-02).
 *
 * <p>Quy tắc:
 * <ul>
 *   <li>Số hợp đồng không trùng trong công ty, không phân biệt hoa thường (kiểm ở service và CSDL).</li>
 *   <li>Không xác định thời hạn thì không có ngày kết thúc; thử việc và xác định thời hạn bắt buộc có, không
 *       trước ngày bắt đầu. Ngày bắt đầu không trước ngày vào làm.</li>
 *   <li>Tạo mới là nháp. Nháp sửa tự do; kích hoạt rồi thì điều khoản không đổi nữa, chỉ chấm dứt được. Hết
 *       hạn và đã chấm dứt chỉ đọc. Muốn đổi điều khoản thì chấm dứt và lập hợp đồng mới.</li>
 *   <li>Một nhân viên không có hai hợp đồng ACTIVE chồng thời gian (kiểm ở service và CSDL).</li>
 * </ul>
 *
 * <p><b>Hết hạn</b> được suy ra theo ngày hiện tại mỗi lần đọc ({@link #statusOn}), không cập nhật bằng job:
 * job trễ hoặc lỗi sẽ làm dữ liệu hiển thị sai, còn suy ra thì luôn đúng từ 0 giờ ngày kế tiếp. Vì vậy cột
 * {@code status} của hợp đồng đã hết hạn vẫn là ACTIVE; mọi truy vấn "đang hiệu lực" phải so cả ngày.
 */
@Entity
@Table(name = "contracts")
public class Contract {

    /** Cảnh báo sắp hết hạn trước 30 ngày (SRS EMP-02). */
    public static final int EXPIRY_WARNING_DAYS = 30;

    private static final int NUMBER_MAX = 50;
    /** Giới hạn cột NUMERIC(15,0). */
    private static final BigDecimal SALARY_LIMIT = new BigDecimal("1000000000000000");

    /** Nội dung hợp đồng do HR nhập. */
    public record Terms(String contractNo, ContractType type, LocalDate startDate, LocalDate endDate,
                        BigDecimal baseSalary, BigDecimal insuranceSalary, LocalDate signedDate) {
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    @Column(name = "employee_id", nullable = false, updatable = false)
    private Long employeeId;

    @Column(name = "contract_no", nullable = false, length = NUMBER_MAX)
    private String contractNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "contract_type", nullable = false, length = 20)
    private ContractType type;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "base_salary", nullable = false, precision = 15, scale = 0)
    private BigDecimal baseSalary;

    @Column(name = "insurance_salary", precision = 15, scale = 0)
    private BigDecimal insuranceSalary;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ContractStatus status;

    @Column(name = "signed_date")
    private LocalDate signedDate;

    @Column(name = "terminated_on")
    private LocalDate terminatedOn;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Version
    private int version;

    protected Contract() {
    }

    /** Tạo hợp đồng nháp cho nhân viên vào làm ngày {@code hireDate}. */
    public static Contract draft(Long companyId, Long employeeId, LocalDate hireDate, Terms terms, LocalDate today,
                                 OffsetDateTime now) {
        Contract contract = new Contract();
        contract.companyId = Objects.requireNonNull(companyId);
        contract.employeeId = Objects.requireNonNull(employeeId);
        contract.status = ContractStatus.DRAFT;
        contract.apply(terms, hireDate, today);
        contract.createdAt = now;
        contract.updatedAt = now;
        return contract;
    }

    /** Sửa hợp đồng nháp. */
    public void revise(Terms terms, LocalDate hireDate, LocalDate today, OffsetDateTime now) {
        requireDraft();
        apply(terms, hireDate, today);
        updatedAt = now;
    }

    /** Nháp → đang hiệu lực. Kiểm lại ngày vào làm vì hồ sơ có thể đã sửa sau khi lập nháp. */
    public void activate(LocalDate hireDate, OffsetDateTime now) {
        requireDraft();
        if (startDate.isBefore(hireDate)) {
            throw ContractRuleException.startBeforeHire();
        }
        status = ContractStatus.ACTIVE;
        updatedAt = now;
    }

    /**
     * Chấm dứt trước hạn; {@code on} là ngày cuối cùng còn hiệu lực, từ ngày bắt đầu đến hôm nay. Hợp đồng đã
     * kích hoạt nhưng chưa tới ngày bắt đầu thì hủy được trong hôm nay.
     */
    public void terminate(LocalDate on, LocalDate today, OffsetDateTime now) {
        if (statusOn(today) != ContractStatus.ACTIVE) {
            throw ContractRuleException.notActive();
        }
        LocalDate earliest = startDate.isAfter(today) ? today : startDate;
        if (on == null || on.isBefore(earliest) || on.isAfter(today)) {
            throw ContractRuleException.terminationDateInvalid();
        }
        status = ContractStatus.TERMINATED;
        terminatedOn = on;
        updatedAt = now;
    }

    /** Trạng thái hiển thị tại {@code today}: ACTIVE đã qua ngày kết thúc là EXPIRED. Ngày kết thúc vẫn còn hiệu lực. */
    public ContractStatus statusOn(LocalDate today) {
        return status == ContractStatus.ACTIVE && endDate != null && endDate.isBefore(today)
                ? ContractStatus.EXPIRED : status;
    }

    /** Số hợp đồng sau chuẩn hóa (gộp khoảng trắng, in hoa), dùng cả khi kiểm trùng trước khi lưu. */
    public static String normalizeNumber(String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
    }

    private void requireDraft() {
        if (status != ContractStatus.DRAFT) {
            throw ContractRuleException.notDraft();
        }
    }

    private void apply(Terms t, LocalDate hireDate, LocalDate today) {
        String number = normalizeNumber(t.contractNo());
        if (number.isEmpty() || number.length() > NUMBER_MAX) {
            throw ContractRuleException.numberInvalid();
        }
        ContractType newType = Objects.requireNonNull(t.type(), "type");
        LocalDate start = Objects.requireNonNull(t.startDate(), "startDate");
        if (newType == ContractType.INDEFINITE) {
            if (t.endDate() != null) {
                throw ContractRuleException.endDateNotAllowed();
            }
        } else if (t.endDate() == null) {
            throw ContractRuleException.endDateRequired();
        } else if (t.endDate().isBefore(start)) {
            throw ContractRuleException.endBeforeStart();
        }
        if (start.isBefore(hireDate)) {
            throw ContractRuleException.startBeforeHire();
        }
        if (t.signedDate() != null && t.signedDate().isAfter(today)) {
            throw ContractRuleException.signedDateInFuture();
        }
        BigDecimal base = wholeVnd(t.baseSalary());
        if (base == null || base.signum() == 0) {
            throw ContractRuleException.salaryInvalid();
        }
        BigDecimal insurance = wholeVnd(t.insuranceSalary());
        contractNo = number;
        type = newType;
        startDate = start;
        endDate = t.endDate();
        baseSalary = base;
        insuranceSalary = insurance;
        signedDate = t.signedDate();
    }

    /** Số đồng nguyên không âm, scale 0; null giữ nguyên null. */
    private static BigDecimal wholeVnd(BigDecimal value) {
        if (value == null) {
            return null;
        }
        if (value.signum() < 0 || value.compareTo(SALARY_LIMIT) >= 0 || value.stripTrailingZeros().scale() > 0) {
            throw ContractRuleException.salaryInvalid();
        }
        return value.setScale(0);
    }

    public Long getId() {
        return id;
    }

    public Long getEmployeeId() {
        return employeeId;
    }

    public String getContractNo() {
        return contractNo;
    }

    public ContractType getType() {
        return type;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public LocalDate getEndDate() {
        return endDate;
    }

    public BigDecimal getBaseSalary() {
        return baseSalary;
    }

    public BigDecimal getInsuranceSalary() {
        return insuranceSalary;
    }

    public LocalDate getSignedDate() {
        return signedDate;
    }

    public LocalDate getTerminatedOn() {
        return terminatedOn;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public int getVersion() {
        return version;
    }
}
