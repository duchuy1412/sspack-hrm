package vn.sspack.hrm.leave.infrastructure.persistence;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import vn.sspack.hrm.leave.domain.Holiday;

public interface HolidayRepository extends JpaRepository<Holiday, Long> {

    List<Holiday> findByCompanyIdAndDateBetweenOrderByDateAsc(Long companyId, LocalDate from, LocalDate to);

    Optional<Holiday> findByIdAndCompanyId(Long id, Long companyId);

    boolean existsByCompanyIdAndDate(Long companyId, LocalDate date);

    boolean existsByCompanyIdAndDateAndIdNot(Long companyId, LocalDate date, Long id);
}
