package vn.sspack.hrm.platform.domain.approval;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import vn.sspack.hrm.platform.application.approval.ApprovalRequestType;

/**
 * Luồng phê duyệt của một loại đơn (PLT-06): 1–3 cấp, số thứ tự liên tục từ 1. Cấp ROLE phải có vai trò, cấp
 * USER phải có tài khoản; việc chúng thuộc công ty do service kiểm vì cần đọc CSDL.
 *
 * <p>Đơn đã gửi không đọc lại bảng này: {@link ApprovalRequest} giữ bản chụp các cấp của riêng nó.
 */
@Entity
@Table(name = "approval_workflows")
public class ApprovalWorkflow {

    public static final int MAX_STEPS = 3;
    public static final int NAME_MAX = 150;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "request_type", nullable = false, length = 40, updatable = false)
    private ApprovalRequestType requestType;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Version
    private int version;

    @ElementCollection
    @CollectionTable(name = "approval_workflow_steps", joinColumns = @JoinColumn(name = "workflow_id"))
    @MapKeyColumn(name = "step_order")
    private Map<Short, ConfiguredStep> steps = new HashMap<>();

    protected ApprovalWorkflow() {
    }

    public static ApprovalWorkflow create(Long companyId, ApprovalRequestType type, String name, boolean active,
                                          Map<Integer, ApprovalStep> steps, OffsetDateTime now) {
        ApprovalWorkflow workflow = new ApprovalWorkflow();
        workflow.companyId = Objects.requireNonNull(companyId);
        workflow.requestType = Objects.requireNonNull(type);
        workflow.configure(name, active, steps, now);
        return workflow;
    }

    /**
     * Thay tên, trạng thái bật và toàn bộ các cấp.
     *
     * @param newSteps cấp theo số thứ tự
     */
    public void configure(String newName, boolean newActive, Map<Integer, ApprovalStep> newSteps, OffsetDateTime now) {
        String trimmed = newName == null ? "" : newName.trim();
        if (trimmed.isEmpty() || trimmed.length() > NAME_MAX) {
            throw ApprovalRuleException.nameInvalid(NAME_MAX);
        }
        validate(newSteps);
        name = trimmed;
        active = newActive;
        // Ghi đè theo khóa thay vì xóa hết rồi thêm: giữ đúng UNIQUE (workflow_id, step_order)
        steps.keySet().removeIf(order -> !newSteps.containsKey(order.intValue()));
        newSteps.forEach((order, step) -> steps.put(order.shortValue(), ConfiguredStep.of(step)));
        updatedAt = now;
    }

    private static void validate(Map<Integer, ApprovalStep> steps) {
        if (steps.isEmpty() || steps.size() > MAX_STEPS) {
            throw ApprovalRuleException.stepCountInvalid(MAX_STEPS);
        }
        int expected = 1;
        for (Map.Entry<Integer, ApprovalStep> entry : new TreeMap<>(steps).entrySet()) {
            if (entry.getKey() != expected++) {
                throw ApprovalRuleException.stepOrderInvalid();
            }
            ApprovalStep step = entry.getValue();
            if (step.type() == ApproverType.ROLE && step.roleId() == null) {
                throw ApprovalRuleException.roleRequired(entry.getKey());
            }
            if (step.type() == ApproverType.USER && step.userId() == null) {
                throw ApprovalRuleException.userRequired(entry.getKey());
            }
        }
    }

    /** Các cấp theo thứ tự. */
    public List<ApprovalStep> orderedSteps() {
        return new TreeMap<>(steps).values().stream().map(ConfiguredStep::toStep).toList();
    }

    public Long getId() {
        return id;
    }

    public Long getCompanyId() {
        return companyId;
    }

    public ApprovalRequestType getRequestType() {
        return requestType;
    }

    public String getName() {
        return name;
    }

    public boolean isActive() {
        return active;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public int getVersion() {
        return version;
    }
}
