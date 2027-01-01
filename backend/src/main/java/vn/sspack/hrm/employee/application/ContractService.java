package vn.sspack.hrm.employee.application;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.sspack.hrm.employee.application.EmployeeAccess.Visibility;
import vn.sspack.hrm.employee.application.EmployeeService.Viewer;
import vn.sspack.hrm.employee.domain.Contract;
import vn.sspack.hrm.employee.domain.Contract.Terms;
import vn.sspack.hrm.employee.domain.ContractStatus;
import vn.sspack.hrm.employee.domain.ContractType;
import vn.sspack.hrm.employee.domain.Employee;
import vn.sspack.hrm.employee.infrastructure.persistence.ContractRepository;
import vn.sspack.hrm.employee.infrastructure.persistence.ContractRepository.ExpiringRow;
import vn.sspack.hrm.employee.infrastructure.persistence.EmployeeRepository;
import vn.sspack.hrm.org.application.OrgDirectory;
import vn.sspack.hrm.org.application.OrgDirectory.DepartmentRef;
import vn.sspack.hrm.platform.application.audit.AuditEntity;
import vn.sspack.hrm.platform.application.audit.AuditLogService;
import vn.sspack.hrm.platform.application.audit.AuditLogService.Action;
import vn.sspack.hrm.shared.api.RequestActor;
import vn.sspack.hrm.shared.error.ApiException;

/**
 * EMP-02: HR lập, sửa nháp, kích hoạt và chấm dứt hợp đồng lao động.
 *
 * <p>Hợp đồng có lương nên hẹp hơn hồ sơ: chỉ người có {@code employee:manage} (trong phạm vi dữ liệu) và chính
 * nhân viên xem được; nhân viên không thấy bản nháp. Quản lý thấy hồ sơ cấp dưới nhưng xem hợp đồng bị 403.
 */
@Service
public class ContractService {

    static final int MAX_EXPIRING_DAYS = 365;

    private final ContractRepository contracts;
    private final EmployeeRepository employees;
    private final EmployeeAccess access;
    private final OrgDirectory org;
    private final AuditLogService audit;
    private final Clock clock;

    public ContractService(ContractRepository contracts, EmployeeRepository employees, EmployeeAccess access,
                           OrgDirectory org, AuditLogService audit, Clock clock) {
        this.contracts = contracts;
        this.employees = employees;
        this.access = access;
        this.org = org;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * @param status     trạng thái tại hôm nay (đã suy ra hết hạn)
     * @param daysLeft   số ngày tới ngày kết thúc khi đang hiệu lực; null nếu không có thời hạn hoặc không còn
     *                   hiệu lực
     * @param editable   người xem sửa và kích hoạt được (nháp)
     * @param terminable người xem chấm dứt được (đang hiệu lực)
     */
    public record ContractView(Long id, Long employeeId, String contractNo, ContractType type, LocalDate startDate,
                               LocalDate endDate, BigDecimal baseSalary, BigDecimal insuranceSalary,
                               LocalDate signedDate, LocalDate terminatedOn, ContractStatus status, Long daysLeft,
                               boolean editable, boolean terminable, int version, OffsetDateTime updatedAt) {
    }

    public record ExpiringContract(Long contractId, String contractNo, ContractType type, LocalDate endDate,
                                   long daysLeft, Long employeeId, String employeeCode, String employeeName,
                                   String departmentName) {
    }

    // ================================================================= đọc

    /** Hợp đồng của một nhân viên, mới nhất trước. */
    @Transactional(readOnly = true)
    public List<ContractView> list(Viewer viewer, long employeeId) {
        Visibility visibility = access.resolve(viewer.companyId(), viewer.userId());
        Employee employee = loadEmployee(viewer.companyId(), employeeId, visibility);
        if (!viewer.canManage() && !visibility.isSelf(employee)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "CONTRACT_ACCESS_DENIED",
                    "Hợp đồng chỉ hiển thị với bộ phận nhân sự và chính nhân viên.");
        }
        return contracts.findByCompanyIdAndEmployeeIdOrderByStartDateDescIdDesc(viewer.companyId(), employeeId)
                .stream()
                .map(c -> view(c, viewer.canManage()))
                .filter(v -> viewer.canManage() || v.status() != ContractStatus.DRAFT)
                .toList();
    }

    /** Hợp đồng ACTIVE kết thúc trong [hôm nay, hôm nay + days], gần nhất trước, trong phạm vi của người xem. */
    @Transactional(readOnly = true)
    public Page<ExpiringContract> expiring(long companyId, long userId, int days, Pageable pageable) {
        if (days < 0 || days > MAX_EXPIRING_DAYS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CONTRACT_DAYS_INVALID",
                    "Số ngày cảnh báo phải từ 0 đến " + MAX_EXPIRING_DAYS + ".");
        }
        Visibility visibility = access.resolve(companyId, userId);
        LocalDate today = today();
        Page<ExpiringRow> page = contracts.findExpiring(companyId, today, today.plusDays(days), visibility.all(),
                visibility.departmentIds(), visibility.selfId(), pageable);
        Map<Long, DepartmentRef> departments = org.departments(companyId,
                page.getContent().stream().map(ExpiringRow::departmentId).collect(Collectors.toSet()));
        return page.map(r -> {
            DepartmentRef department = departments.get(r.departmentId());
            return new ExpiringContract(r.contractId(), r.contractNo(), r.type(), r.endDate(),
                    ChronoUnit.DAYS.between(today, r.endDate()), r.employeeId(), r.employeeCode(), r.employeeName(),
                    department == null ? null : department.name());
        });
    }

    // ================================================================= ghi (controller yêu cầu employee:manage)

    @Transactional
    public ContractView create(RequestActor actor, long employeeId, Terms terms) {
        Employee employee = loadEmployee(actor.companyId(), employeeId,
                access.resolve(actor.companyId(), actor.userId()));
        requireWorking(employee);
        String number = Contract.normalizeNumber(terms.contractNo());
        if (contracts.existsByCompanyIdAndContractNo(actor.companyId(), number)) {
            throw numberExists(number);
        }
        Contract contract = save(Contract.draft(actor.companyId(), employeeId, employee.getHireDate(), terms, today(),
                now()));
        audit.record(actor.companyId(), actor.userId(), Action.CREATE, AuditEntity.CONTRACTS, contract.getId(), null,
                snapshot(contract), actor.ipAddress());
        return view(contract, true);
    }

    @Transactional
    public ContractView update(RequestActor actor, long id, int version, Terms terms) {
        Contract contract = loadForWrite(actor, id, version);
        Employee employee = employeeOf(contract);
        requireWorking(employee);
        // Kiểm trùng trước khi sửa entity: truy vấn sau khi sửa sẽ làm Hibernate flush sớm.
        String number = Contract.normalizeNumber(terms.contractNo());
        if (contracts.existsByCompanyIdAndContractNoAndIdNot(actor.companyId(), number, id)) {
            throw numberExists(number);
        }
        Map<String, Object> before = snapshot(contract);
        BigDecimal oldBase = contract.getBaseSalary();
        BigDecimal oldInsurance = contract.getInsuranceSalary();
        contract.revise(terms, employee.getHireDate(), today(), now());
        contract = save(contract);
        Map<String, Object> after = snapshot(contract);
        if (!Objects.equals(oldBase, contract.getBaseSalary())
                || !Objects.equals(oldInsurance, contract.getInsuranceSalary())) {
            after.put("salaryChanged", true);
        }
        audit.record(actor.companyId(), actor.userId(), Action.UPDATE, AuditEntity.CONTRACTS, id, before, after,
                actor.ipAddress());
        return view(contract, true);
    }

    @Transactional
    public ContractView activate(RequestActor actor, long id, int version) {
        Contract contract = loadForWrite(actor, id, version);
        Employee employee = employeeOf(contract);
        requireWorking(employee);
        boolean overlaps = contracts.overlapsActive(id);
        Map<String, Object> before = snapshot(contract);
        contract.activate(employee.getHireDate(), now());
        if (overlaps) {
            throw overlap();
        }
        contract = save(contract);
        audit.record(actor.companyId(), actor.userId(), Action.UPDATE, AuditEntity.CONTRACTS, id, before,
                snapshot(contract), actor.ipAddress());
        return view(contract, true);
    }

    @Transactional
    public ContractView terminate(RequestActor actor, long id, int version, LocalDate terminatedOn) {
        Contract contract = loadForWrite(actor, id, version);
        Map<String, Object> before = snapshot(contract);
        contract.terminate(terminatedOn, today(), now());
        contract = save(contract);
        audit.record(actor.companyId(), actor.userId(), Action.UPDATE, AuditEntity.CONTRACTS, id, before,
                snapshot(contract), actor.ipAddress());
        return view(contract, true);
    }

    // ================================================================= nội bộ

    /** Nhân viên ngoài phạm vi trả 404 như không tồn tại. */
    private Employee loadEmployee(long companyId, long employeeId, Visibility visibility) {
        return employees.findByIdAndCompanyId(employeeId, companyId)
                .filter(visibility::covers)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "EMPLOYEE_NOT_FOUND",
                        "Không tìm thấy nhân viên."));
    }

    private Contract loadForWrite(RequestActor actor, long id, int version) {
        Visibility visibility = access.resolve(actor.companyId(), actor.userId());
        Contract contract = contracts.findByIdAndCompanyId(id, actor.companyId())
                .filter(c -> visibility.covers(employeeOf(c)))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CONTRACT_NOT_FOUND",
                        "Không tìm thấy hợp đồng."));
        if (contract.getVersion() != version) {
            throw new ApiException(HttpStatus.CONFLICT, "CONCURRENT_MODIFICATION",
                    "Hợp đồng vừa được người khác sửa. Hãy tải lại trang rồi thử lại.");
        }
        return contract;
    }

    private Employee employeeOf(Contract contract) {
        return employees.findById(contract.getEmployeeId()).orElseThrow();
    }

    /** Người đã nghỉ việc không lập hay kích hoạt hợp đồng mới; chấm dứt hợp đồng còn lại thì vẫn được. */
    private static void requireWorking(Employee employee) {
        if (employee.getStatus().isLeft()) {
            throw new ApiException(HttpStatus.CONFLICT, "CONTRACT_EMPLOYEE_LEFT",
                    "Nhân viên đã nghỉ việc, không lập hoặc kích hoạt hợp đồng được.");
        }
    }

    /** Lưu và flush; hai người ghi cùng lúc thì ràng buộc trong CSDL chặn trùng số và chồng thời gian. */
    private Contract save(Contract contract) {
        try {
            return contracts.saveAndFlush(contract);
        } catch (DataIntegrityViolationException e) {
            String message = String.valueOf(e.getMostSpecificCause().getMessage());
            if (message.contains("ex_contracts_no_overlap")) {
                throw overlap();
            }
            if (message.contains("contract_no")) {
                throw numberExists(contract.getContractNo());
            }
            throw e;
        }
    }

    private ContractView view(Contract c, boolean canManage) {
        LocalDate today = today();
        ContractStatus status = c.statusOn(today);
        Long daysLeft = status == ContractStatus.ACTIVE && c.getEndDate() != null
                ? ChronoUnit.DAYS.between(today, c.getEndDate()) : null;
        return new ContractView(c.getId(), c.getEmployeeId(), c.getContractNo(), c.getType(), c.getStartDate(),
                c.getEndDate(), c.getBaseSalary(), c.getInsuranceSalary(), c.getSignedDate(), c.getTerminatedOn(),
                status, daysLeft, canManage && status == ContractStatus.DRAFT,
                canManage && status == ContractStatus.ACTIVE, c.getVersion(), c.getUpdatedAt());
    }

    /**
     * Không ghi số lương: người có {@code audit:read} (vd Admin) không được xem lương (SRS mục 2 và 6). Khi sửa
     * nháp làm đổi lương thì chỉ ghi dấu {@code salaryChanged}; lương của hợp đồng đã kích hoạt không sửa được
     * nên giá trị cuối luôn còn ở chính hợp đồng.
     */
    private Map<String, Object> snapshot(Contract c) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("employeeId", c.getEmployeeId());
        value.put("contractNo", c.getContractNo());
        value.put("contractType", c.getType().name());
        value.put("startDate", c.getStartDate().toString());
        value.put("endDate", text(c.getEndDate()));
        value.put("signedDate", text(c.getSignedDate()));
        value.put("status", c.statusOn(today()).name());
        value.put("terminatedOn", text(c.getTerminatedOn()));
        return value;
    }

    private static String text(LocalDate date) {
        return date == null ? null : date.toString();
    }

    private static ApiException numberExists(String number) {
        return new ApiException(HttpStatus.CONFLICT, "CONTRACT_NO_EXISTS", "Số hợp đồng " + number + " đã tồn tại.");
    }

    private static ApiException overlap() {
        return new ApiException(HttpStatus.CONFLICT, "CONTRACT_OVERLAP",
                "Nhân viên đã có hợp đồng hiệu lực trong khoảng thời gian này.");
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}
