package vn.sspack.hrm.leave.application;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.sspack.hrm.leave.domain.Holiday;
import vn.sspack.hrm.leave.infrastructure.persistence.HolidayRepository;
import vn.sspack.hrm.platform.application.audit.AuditEntity;
import vn.sspack.hrm.platform.application.audit.AuditLogService;
import vn.sspack.hrm.platform.application.audit.AuditLogService.Action;
import vn.sspack.hrm.shared.api.RequestActor;
import vn.sspack.hrm.shared.error.ApiException;

/**
 * LEV-06: danh mục ngày lễ theo năm. Đổi danh mục không tính lại số ngày của đơn nghỉ đã gửi.
 */
@Service
public class HolidayService {

    public record HolidayView(Long id, LocalDate date, String name, boolean fixedSolar, int version) {
    }

    public record SaveCommand(LocalDate date, String name, boolean fixedSolar) {
    }

    public record UpdateCommand(LocalDate date, String name, boolean fixedSolar, int version) {
    }

    /**
     * @param copied   ngày vừa thêm
     * @param existing số ngày cố định đã có sẵn ở năm đích nên bỏ qua
     * @param manual   tên các ngày của năm trước không sao chép (lễ âm lịch, nghỉ bù, 29/02): HR nhập tay
     */
    public record CopyResult(List<HolidayView> copied, int existing, List<String> manual) {
    }

    private final HolidayRepository holidays;
    private final AuditLogService audit;
    private final Clock clock;

    public HolidayService(HolidayRepository holidays, AuditLogService audit, Clock clock) {
        this.holidays = holidays;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<HolidayView> list(long companyId, Integer year) {
        int y = year == null ? LocalDate.now(clock).getYear() : year;
        LeaveChecks.year(y);
        return inYear(companyId, y).stream().map(HolidayService::view).toList();
    }

    /** Tập ngày lễ trong khoảng, đầu vào của {@code LeaveDayCalculator}. */
    @Transactional(readOnly = true)
    public Set<LocalDate> datesBetween(long companyId, LocalDate from, LocalDate to) {
        return holidays.findByCompanyIdAndDateBetweenOrderByDateAsc(companyId, from, to).stream()
                .map(Holiday::getDate).collect(Collectors.toSet());
    }

    @Transactional
    public HolidayView create(RequestActor actor, SaveCommand command) {
        LeaveChecks.year(command.date().getYear());
        if (holidays.existsByCompanyIdAndDate(actor.companyId(), command.date())) {
            throw dateExists();
        }
        return view(insert(actor, command.date(), command.name(), command.fixedSolar()));
    }

    @Transactional
    public HolidayView update(RequestActor actor, long id, UpdateCommand command) {
        LeaveChecks.year(command.date().getYear());
        Holiday holiday = load(actor.companyId(), id);
        LeaveChecks.version(holiday.getVersion(), command.version());
        if (holidays.existsByCompanyIdAndDateAndIdNot(actor.companyId(), command.date(), id)) {
            throw dateExists();
        }
        Map<String, Object> before = snapshot(holiday);
        holiday.update(command.date(), command.name(), command.fixedSolar(), OffsetDateTime.now(clock));
        save(holiday);
        audit.record(actor.companyId(), actor.userId(), Action.UPDATE, AuditEntity.HOLIDAYS, id, before,
                snapshot(holiday), actor.ipAddress());
        return view(holiday);
    }

    @Transactional
    public void delete(RequestActor actor, long id) {
        Holiday holiday = load(actor.companyId(), id);
        holidays.delete(holiday);
        holidays.flush();
        audit.record(actor.companyId(), actor.userId(), Action.DELETE, AuditEntity.HOLIDAYS, id, snapshot(holiday),
                null, actor.ipAddress());
    }

    /** Sao chép các ngày dương lịch cố định của năm trước sang {@code year}; chạy lại chỉ thêm ngày còn thiếu. */
    @Transactional
    public CopyResult copyFromPreviousYear(RequestActor actor, int year) {
        LeaveChecks.year(year);
        List<Holiday> source = inYear(actor.companyId(), year - 1);
        if (source.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "HOLIDAY_SOURCE_EMPTY",
                    "Năm " + (year - 1) + " chưa có ngày lễ nào để sao chép.");
        }
        Set<LocalDate> present = inYear(actor.companyId(), year).stream().map(Holiday::getDate)
                .collect(Collectors.toSet());
        List<HolidayView> copied = new ArrayList<>();
        List<String> manual = new ArrayList<>();
        int existing = 0;
        for (Holiday holiday : source) {
            Optional<LocalDate> target = holiday.dateIn(year);
            if (target.isEmpty()) {
                manual.add(holiday.getName());
            } else if (present.contains(target.get())) {
                existing++;
            } else {
                copied.add(view(insert(actor, target.get(), holiday.getName(), true)));
            }
        }
        return new CopyResult(copied, existing, manual);
    }

    private Holiday insert(RequestActor actor, LocalDate date, String name, boolean fixedSolar) {
        Holiday holiday = save(Holiday.create(actor.companyId(), date, name, fixedSolar, OffsetDateTime.now(clock)));
        audit.record(actor.companyId(), actor.userId(), Action.CREATE, AuditEntity.HOLIDAYS, holiday.getId(), null,
                snapshot(holiday), actor.ipAddress());
        return holiday;
    }

    /** Hai người thêm cùng một ngày cùng lúc thì ràng buộc UNIQUE trong CSDL chặn lại. */
    private Holiday save(Holiday holiday) {
        try {
            return holidays.saveAndFlush(holiday);
        } catch (DataIntegrityViolationException e) {
            throw dateExists();
        }
    }

    private List<Holiday> inYear(long companyId, int year) {
        return holidays.findByCompanyIdAndDateBetweenOrderByDateAsc(companyId, LocalDate.of(year, 1, 1),
                LocalDate.of(year, 12, 31));
    }

    private Holiday load(long companyId, long id) {
        return holidays.findByIdAndCompanyId(id, companyId).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND, "HOLIDAY_NOT_FOUND", "Không tìm thấy ngày lễ."));
    }

    private static ApiException dateExists() {
        return new ApiException(HttpStatus.CONFLICT, "HOLIDAY_DATE_EXISTS", "Ngày này đã có trong danh mục ngày lễ.");
    }

    private static HolidayView view(Holiday h) {
        return new HolidayView(h.getId(), h.getDate(), h.getName(), h.isFixedSolar(), h.getVersion());
    }

    private static Map<String, Object> snapshot(Holiday h) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("date", h.getDate().toString());
        value.put("name", h.getName());
        value.put("fixedSolar", h.isFixedSolar());
        return value;
    }
}
