package vn.sspack.hrm.leave.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.sspack.hrm.leave.domain.LeaveType;
import vn.sspack.hrm.leave.infrastructure.persistence.LeaveTypeRepository;
import vn.sspack.hrm.platform.application.audit.AuditEntity;
import vn.sspack.hrm.platform.application.audit.AuditLogService;
import vn.sspack.hrm.platform.application.audit.AuditLogService.Action;
import vn.sspack.hrm.shared.api.RequestActor;
import vn.sspack.hrm.shared.error.ApiException;

/** LEV-01: HR cấu hình loại nghỉ. Không có xóa: loại không dùng nữa thì tắt. */
@Service
public class LeaveTypeService {

    public record LeaveTypeView(Long id, String code, String name, boolean deductBalance, boolean paid,
                                BigDecimal maxDaysPerRequest, boolean active, int version) {
    }

    public record CreateCommand(String code, String name, boolean deductBalance, boolean paid,
                                BigDecimal maxDaysPerRequest) {
    }

    public record UpdateCommand(String name, boolean deductBalance, boolean paid, BigDecimal maxDaysPerRequest,
                                int version) {
    }

    public record StatusCommand(boolean active, int version) {
    }

    private final LeaveTypeRepository types;
    private final AuditLogService audit;
    private final Clock clock;

    public LeaveTypeService(LeaveTypeRepository types, AuditLogService audit, Clock clock) {
        this.types = types;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<LeaveTypeView> list(long companyId, boolean includeInactive) {
        return types.findByCompanyIdOrderByIdAsc(companyId).stream()
                .filter(t -> includeInactive || t.isActive())
                .map(LeaveTypeService::view)
                .toList();
    }

    @Transactional
    public LeaveTypeView create(RequestActor actor, CreateCommand command) {
        LeaveType type = LeaveType.create(actor.companyId(), command.code(), command.name(),
                command.deductBalance(), command.paid(), command.maxDaysPerRequest(), now());
        if (types.existsByCompanyIdAndCode(actor.companyId(), type.getCode())) {
            throw new ApiException(HttpStatus.CONFLICT, "LEAVE_TYPE_CODE_EXISTS",
                    "Mã loại nghỉ " + type.getCode() + " đã tồn tại.");
        }
        type = types.saveAndFlush(type);
        audit.record(actor.companyId(), actor.userId(), Action.CREATE, AuditEntity.LEAVE_TYPES, type.getId(), null,
                snapshot(type), actor.ipAddress());
        return view(type);
    }

    @Transactional
    public LeaveTypeView update(RequestActor actor, long id, UpdateCommand command) {
        LeaveType type = load(actor.companyId(), id);
        LeaveChecks.version(type.getVersion(), command.version());
        Map<String, Object> before = snapshot(type);
        type.update(command.name(), command.deductBalance(), command.paid(), command.maxDaysPerRequest(),
                types.hasRequests(id), now());
        return saved(actor, type, before);
    }

    @Transactional
    public LeaveTypeView changeStatus(RequestActor actor, long id, StatusCommand command) {
        LeaveType type = load(actor.companyId(), id);
        LeaveChecks.version(type.getVersion(), command.version());
        if (type.isActive() == command.active()) {
            return view(type);
        }
        Map<String, Object> before = snapshot(type);
        type.setActive(command.active(), now());
        return saved(actor, type, before);
    }

    private LeaveTypeView saved(RequestActor actor, LeaveType type, Map<String, Object> before) {
        types.flush();
        audit.record(actor.companyId(), actor.userId(), Action.UPDATE, AuditEntity.LEAVE_TYPES, type.getId(), before,
                snapshot(type), actor.ipAddress());
        return view(type);
    }

    private LeaveType load(long companyId, long id) {
        return types.findByIdAndCompanyId(id, companyId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                "LEAVE_TYPE_NOT_FOUND", "Không tìm thấy loại nghỉ."));
    }

    private static LeaveTypeView view(LeaveType t) {
        return new LeaveTypeView(t.getId(), t.getCode(), t.getName(), t.isDeductBalance(), t.isPaid(),
                t.getMaxDaysPerRequest(), t.isActive(), t.getVersion());
    }

    private static Map<String, Object> snapshot(LeaveType t) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("code", t.getCode());
        value.put("name", t.getName());
        value.put("deductBalance", t.isDeductBalance());
        value.put("paid", t.isPaid());
        value.put("maxDaysPerRequest", t.getMaxDaysPerRequest());
        value.put("active", t.isActive());
        return value;
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}
