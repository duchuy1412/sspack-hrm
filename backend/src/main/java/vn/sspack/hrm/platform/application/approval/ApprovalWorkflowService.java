package vn.sspack.hrm.platform.application.approval;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.sspack.hrm.platform.application.approval.ApprovalWorkflowViews.ApproverOptions;
import vn.sspack.hrm.platform.application.approval.ApprovalWorkflowViews.RoleOption;
import vn.sspack.hrm.platform.application.approval.ApprovalWorkflowViews.SaveWorkflowCommand;
import vn.sspack.hrm.platform.application.approval.ApprovalWorkflowViews.StepCommand;
import vn.sspack.hrm.platform.application.approval.ApprovalWorkflowViews.StepView;
import vn.sspack.hrm.platform.application.approval.ApprovalWorkflowViews.UserOption;
import vn.sspack.hrm.platform.application.approval.ApprovalWorkflowViews.WorkflowView;
import vn.sspack.hrm.platform.application.audit.AuditEntity;
import vn.sspack.hrm.platform.application.audit.AuditLogService;
import vn.sspack.hrm.platform.application.audit.AuditLogService.Action;
import vn.sspack.hrm.platform.domain.approval.ApprovalRuleException;
import vn.sspack.hrm.platform.domain.approval.ApprovalStep;
import vn.sspack.hrm.platform.domain.approval.ApprovalWorkflow;
import vn.sspack.hrm.platform.domain.auth.Role;
import vn.sspack.hrm.platform.domain.auth.UserAccount;
import vn.sspack.hrm.platform.domain.auth.UserStatus;
import vn.sspack.hrm.platform.infrastructure.persistence.ApprovalWorkflowRepository;
import vn.sspack.hrm.platform.infrastructure.persistence.RoleRepository;
import vn.sspack.hrm.platform.infrastructure.persistence.UserAccountRepository;
import vn.sspack.hrm.shared.api.RequestActor;
import vn.sspack.hrm.shared.error.ApiException;

/**
 * PLT-06: HR cấu hình luồng phê duyệt cho từng loại đơn. Thay đổi chỉ áp dụng cho đơn gửi sau đó: đơn đang chạy
 * dùng bản chụp các cấp của riêng nó (xem {@link ApprovalEngine}).
 */
@Service
public class ApprovalWorkflowService {

    private final ApprovalWorkflowRepository workflows;
    private final RoleRepository roles;
    private final UserAccountRepository users;
    private final AuditLogService audit;
    private final Clock clock;

    public ApprovalWorkflowService(ApprovalWorkflowRepository workflows, RoleRepository roles,
                                   UserAccountRepository users, AuditLogService audit, Clock clock) {
        this.workflows = workflows;
        this.roles = roles;
        this.users = users;
        this.audit = audit;
        this.clock = clock;
    }

    /** Mọi loại đơn theo thứ tự khai báo, kể cả loại chưa cấu hình. */
    @Transactional(readOnly = true)
    public List<WorkflowView> list(long companyId) {
        List<ApprovalWorkflow> configured = workflows.findByCompanyId(companyId);
        Names names = names(companyId, configured.stream().flatMap(w -> w.orderedSteps().stream()).toList());
        Map<ApprovalRequestType, ApprovalWorkflow> byType = configured.stream()
                .collect(Collectors.toMap(ApprovalWorkflow::getRequestType, Function.identity()));
        return Arrays.stream(ApprovalRequestType.values())
                .map(type -> Optional.ofNullable(byType.get(type)).map(w -> toView(w, names))
                        .orElseGet(() -> new WorkflowView(type, false, null, false, List.of(), null, null)))
                .toList();
    }

    /** Vai trò và tài khoản đang hoạt động để chọn làm người duyệt; chỉ gồm mã và tên hiển thị. */
    @Transactional(readOnly = true)
    public ApproverOptions approverOptions(long companyId) {
        return new ApproverOptions(
                roles.findByCompanyIdOrderByName(companyId).stream()
                        .map(r -> new RoleOption(r.getId(), r.getCode(), r.getName())).toList(),
                users.findByCompanyIdAndStatusOrderByEmail(companyId, UserStatus.ACTIVE).stream()
                        .map(u -> new UserOption(u.getId(), u.getEmail())).toList());
    }

    /** Thay cấu hình của một loại đơn; loại chưa cấu hình thì tạo mới. */
    @Transactional
    public WorkflowView save(RequestActor actor, ApprovalRequestType type, SaveWorkflowCommand command) {
        long companyId = actor.companyId();
        Optional<ApprovalWorkflow> existing = workflows.findByCompanyIdAndRequestType(companyId, type);
        if (!Objects.equals(existing.map(ApprovalWorkflow::getVersion).orElse(null), command.version())) {
            throw staleVersion();
        }
        // Kiểm trước khi sửa entity: truy vấn sau đó sẽ flush cấu hình dở dang xuống CSDL
        Map<Integer, ApprovalStep> steps = toSteps(command.steps());
        Names names = names(companyId, List.copyOf(steps.values()));
        ensureTargetsExist(steps, names);
        Map<String, Object> before = existing
                .map(w -> snapshot(w, names(companyId, w.orderedSteps()))).orElse(null);

        ApprovalWorkflow workflow;
        if (existing.isPresent()) {
            workflow = existing.get();
            workflow.configure(command.name(), command.active(), steps, now());
        } else {
            workflow = ApprovalWorkflow.create(companyId, type, command.name(), command.active(), steps, now());
        }
        try {
            workflow = workflows.saveAndFlush(workflow);
        } catch (DataIntegrityViolationException e) {
            // Hai HR cùng cấu hình lần đầu một loại đơn
            throw staleVersion();
        }
        audit.record(companyId, actor.userId(), before == null ? Action.CREATE : Action.UPDATE,
                AuditEntity.APPROVAL_WORKFLOWS, workflow.getId(), before, snapshot(workflow, names),
                actor.ipAddress());
        return toView(workflow, names);
    }

    // ================================================================= nội bộ

    /** Tên hiển thị của vai trò, tài khoản được các cấp nhắc tới; chỉ có những mã thuộc công ty. */
    private record Names(Map<Long, Role> roles, Map<Long, UserAccount> users) {

        String roleName(Long id) {
            return id == null || !roles.containsKey(id) ? null : roles.get(id).getName();
        }

        String email(Long id) {
            return id == null || !users.containsKey(id) ? null : users.get(id).getEmail();
        }
    }

    private Names names(long companyId, List<ApprovalStep> steps) {
        List<Long> roleIds = steps.stream().map(ApprovalStep::roleId).filter(Objects::nonNull).distinct().toList();
        List<Long> userIds = steps.stream().map(ApprovalStep::userId).filter(Objects::nonNull).distinct().toList();
        return new Names(
                roleIds.isEmpty() ? Map.of() : roles.findByCompanyIdAndIdIn(companyId, roleIds).stream()
                        .collect(Collectors.toMap(Role::getId, Function.identity())),
                userIds.isEmpty() ? Map.of() : users.findByCompanyIdAndIdIn(companyId, userIds).stream()
                        .collect(Collectors.toMap(UserAccount::getId, Function.identity())));
    }

    private static Map<Integer, ApprovalStep> toSteps(List<StepCommand> commands) {
        Map<Integer, ApprovalStep> steps = new LinkedHashMap<>();
        for (StepCommand c : commands) {
            if (steps.put(c.stepOrder(), new ApprovalStep(c.approverType(), c.roleId(), c.userId())) != null) {
                throw ApprovalRuleException.stepOrderInvalid();
            }
        }
        return steps;
    }

    /** Tài khoản bị khóa cũng bị từ chối: cấp đó sẽ luôn bị bỏ qua mà HR không biết. */
    private static void ensureTargetsExist(Map<Integer, ApprovalStep> steps, Names names) {
        steps.forEach((order, step) -> {
            if (step.roleId() != null && !names.roles().containsKey(step.roleId())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "APPROVAL_STEP_ROLE_UNKNOWN",
                        "Cấp " + order + ": vai trò không tồn tại.", Map.of("step", order));
            }
            if (step.userId() != null
                    && (!names.users().containsKey(step.userId()) || !names.users().get(step.userId()).isEnabled())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "APPROVAL_STEP_USER_UNKNOWN",
                        "Cấp " + order + ": tài khoản không tồn tại hoặc không còn hoạt động.",
                        Map.of("step", order));
            }
        });
    }

    private static WorkflowView toView(ApprovalWorkflow w, Names names) {
        List<StepView> steps = new ArrayList<>();
        for (ApprovalStep s : w.orderedSteps()) {
            steps.add(new StepView(steps.size() + 1, s.type(), s.roleId(), names.roleName(s.roleId()), s.userId(),
                    names.email(s.userId())));
        }
        return new WorkflowView(w.getRequestType(), true, w.getName(), w.isActive(), steps, w.getVersion(),
                w.getUpdatedAt());
    }

    /** Các cấp ghi thành chữ để màn nhật ký đọc được, vd {@code "2. ROLE Nhân sự"}. */
    private static Map<String, Object> snapshot(ApprovalWorkflow w, Names names) {
        List<String> steps = new ArrayList<>();
        for (ApprovalStep s : w.orderedSteps()) {
            String target = switch (s.type()) {
                case ROLE -> " " + names.roleName(s.roleId());
                case USER -> " " + names.email(s.userId());
                case DIRECT_MANAGER, DEPARTMENT_HEAD -> "";
            };
            steps.add((steps.size() + 1) + ". " + s.type() + target);
        }
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("requestType", w.getRequestType().name());
        value.put("name", w.getName());
        value.put("active", w.isActive());
        value.put("steps", steps);
        return value;
    }

    private static ApiException staleVersion() {
        return new ApiException(HttpStatus.CONFLICT, "CONCURRENT_MODIFICATION",
                "Dữ liệu vừa được người khác thay đổi. Vui lòng tải lại và thử lại.");
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}
