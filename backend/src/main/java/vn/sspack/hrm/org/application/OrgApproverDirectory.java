package vn.sspack.hrm.org.application;

import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.sspack.hrm.employee.application.EmployeeRefService;
import vn.sspack.hrm.employee.application.EmployeeRefService.EmployeeRef;
import vn.sspack.hrm.platform.application.approval.ApproverDirectory;

/**
 * Trả lời bộ máy phê duyệt (PLT-06) ai là quản lý trực tiếp, trưởng đơn vị của người gửi. Người đã nghỉ việc bị
 * loại ở đây; tài khoản có đang hoạt động hay không do bộ máy phê duyệt kiểm.
 *
 * <p>Trưởng đơn vị gần nhất chưa có tài khoản thì trả rỗng, không leo tiếp: cấp đó được bỏ qua thay vì chuyển đơn
 * cho một cấp trên không ngờ tới.
 */
@Service
@Transactional(readOnly = true)
public class OrgApproverDirectory implements ApproverDirectory {

    private final EmployeeRefService employeeRefs;
    private final DepartmentHeadResolver headResolver;

    public OrgApproverDirectory(EmployeeRefService employeeRefs, DepartmentHeadResolver headResolver) {
        this.employeeRefs = employeeRefs;
        this.headResolver = headResolver;
    }

    @Override
    public Optional<Long> directManagerUserId(long companyId, long requesterUserId) {
        return employeeRefs.byUser(companyId, requesterUserId)
                .flatMap(requester -> employeeRefs.directManager(companyId, requester.id()))
                .filter(EmployeeRef::working)
                .map(EmployeeRef::userId);
    }

    @Override
    public Optional<Long> departmentHeadUserId(long companyId, long requesterUserId) {
        return employeeRefs.byUser(companyId, requesterUserId)
                .flatMap(requester -> headResolver.firstLevelApprover(companyId, requester.departmentId(),
                        requester.id()))
                .map(headId -> employeeRefs.refs(companyId, Set.of(headId)).get(headId))
                .map(EmployeeRef::userId);
    }
}
