package vn.sspack.hrm.leave.domain;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Optional;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Ngày lễ của công ty (LEV-06), không tính vào số ngày nghỉ. {@code fixedSolar}: lễ rơi đúng ngày dương lịch
 * đó mỗi năm nên sao chép được sang năm sau; lễ âm lịch và ngày nghỉ bù phải nhập tay.
 */
@Entity
@Table(name = "holidays")
public class Holiday {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    @Column(name = "holiday_date", nullable = false)
    private LocalDate date;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(name = "is_fixed_solar", nullable = false)
    private boolean fixedSolar;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Version
    private int version;

    protected Holiday() {
    }

    public static Holiday create(Long companyId, LocalDate date, String name, boolean fixedSolar,
                                 OffsetDateTime now) {
        Holiday holiday = new Holiday();
        holiday.companyId = Objects.requireNonNull(companyId);
        holiday.update(date, name, fixedSolar, now);
        return holiday;
    }

    public void update(LocalDate newDate, String newName, boolean newFixedSolar, OffsetDateTime now) {
        date = Objects.requireNonNull(newDate);
        name = Objects.requireNonNull(newName).trim();
        fixedSolar = newFixedSolar;
        updatedAt = now;
    }

    /** Ngày tương ứng ở năm khác; rỗng nếu không sao chép được (không cố định, hoặc 29/02 ở năm không nhuận). */
    public Optional<LocalDate> dateIn(int year) {
        if (!fixedSolar) {
            return Optional.empty();
        }
        try {
            return Optional.of(LocalDate.of(year, date.getMonthValue(), date.getDayOfMonth()));
        } catch (DateTimeException e) {
            return Optional.empty();
        }
    }

    public Long getId() {
        return id;
    }

    public LocalDate getDate() {
        return date;
    }

    public String getName() {
        return name;
    }

    public boolean isFixedSolar() {
        return fixedSolar;
    }

    public int getVersion() {
        return version;
    }
}
