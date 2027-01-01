package vn.sspack.hrm.platform.application.approval;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Component;

import vn.sspack.hrm.platform.domain.approval.ApprovalStep;
import vn.sspack.hrm.platform.domain.approval.StepApprovers;
import vn.sspack.hrm.platform.infrastructure.persistence.UserAccountRepository;

/**
 * Đổi quy tắc của một cấp thành các tài khoản duyệt được (PLT-06). Chỉ trả tài khoản ACTIVE của công ty và
 * không bao giờ có chính người gửi.
 */
@Component
class ApproverResolver {

    private final ApproverDirectory directory;
    private final UserAccountRepository users;

    ApproverResolver(ApproverDirectory directory, UserAccountRepository users) {
        this.directory = directory;
        this.users = users;
    }

    StepApprovers forRequester(long companyId, long requesterUserId) {
        return step -> resolve(companyId, requesterUserId, step);
    }

    private Set<Long> resolve(long companyId, long requester, ApprovalStep step) {
        return switch (step.type()) {
            case DIRECT_MANAGER -> {
                // Quản lý không duyệt được (chưa khai báo, tài khoản khóa) cũng chuyển sang trưởng đơn vị
                Set<Long> manager = eligible(companyId, requester, directory.directManagerUserId(companyId, requester));
                yield manager.isEmpty() ? departmentHead(companyId, requester) : manager;
            }
            case DEPARTMENT_HEAD -> departmentHead(companyId, requester);
            case ROLE -> {
                Set<Long> members = new HashSet<>(users.findActiveIdsByRole(companyId, step.roleId()));
                members.remove(requester);
                yield members;
            }
            case USER -> eligible(companyId, requester, Optional.of(step.userId()));
        };
    }

    private Set<Long> departmentHead(long companyId, long requester) {
        return eligible(companyId, requester, directory.departmentHeadUserId(companyId, requester));
    }

    private Set<Long> eligible(long companyId, long requester, Optional<Long> candidate) {
        return candidate.filter(id -> id != requester)
                .map(id -> users.findActiveIds(companyId, Set.of(id)))
                .orElse(Set.of());
    }
}
