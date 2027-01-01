package vn.sspack.hrm.employee.application;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import vn.sspack.hrm.employee.domain.EmploymentEventType;
import vn.sspack.hrm.employee.domain.EmploymentHistory;
import vn.sspack.hrm.employee.infrastructure.persistence.EmploymentHistoryRepository;
import vn.sspack.hrm.platform.application.audit.AuditEntity;
import vn.sspack.hrm.platform.application.audit.AuditLogService;
import vn.sspack.hrm.platform.application.audit.AuditLogService.Action;
import vn.sspack.hrm.shared.api.RequestActor;

/** Thêm một dòng quá trình công tác kèm audit, trong transaction của người gọi (EMP-03). */
@Component
class EmploymentHistoryRecorder {

    private final EmploymentHistoryRepository histories;
    private final AuditLogService audit;

    EmploymentHistoryRecorder(EmploymentHistoryRepository histories, AuditLogService audit) {
        this.histories = histories;
        this.audit = audit;
    }

    EmploymentHistory append(RequestActor actor, EmploymentHistory entry) {
        EmploymentHistory saved = histories.save(entry);
        audit.record(actor.companyId(), actor.userId(), Action.CREATE, AuditEntity.EMPLOYMENT_HISTORIES,
                saved.getId(), null, snapshot(saved), actor.ipAddress());
        return saved;
    }

    /**
     * Ghi chú của dòng điều chỉnh lương có thể nhắc tới mức lương, mà người có {@code audit:read} không được xem
     * lương, nên không đưa vào nhật ký (giống {@link ContractService}).
     */
    private static Map<String, Object> snapshot(EmploymentHistory h) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("employeeId", h.getEmployeeId());
        value.put("eventType", h.getType().name());
        value.put("effectiveDate", h.getEffectiveDate().toString());
        value.put("departmentId", h.getDepartmentId());
        value.put("positionId", h.getPositionId());
        value.put("decisionNo", h.getDecisionNo());
        if (h.getType() != EmploymentEventType.SALARY_CHANGE) {
            value.put("note", h.getNote());
        }
        return value;
    }
}
