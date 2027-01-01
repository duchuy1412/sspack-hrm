package vn.sspack.hrm.platform.infrastructure.persistence;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import vn.sspack.hrm.platform.domain.auth.UserAccount;
import vn.sspack.hrm.platform.domain.auth.UserStatus;
import vn.sspack.hrm.shared.security.DataScope;

public interface UserAccountRepository extends JpaRepository<UserAccount, Long> {

    /**
     * Tìm tài khoản theo email (không phân biệt hoa thường) và khóa dòng để các lần đăng nhập đồng thời
     * cập nhật bộ đếm sai tuần tự. MVP single-tenant nên email là duy nhất trong hệ thống.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from UserAccount u where lower(u.email) = lower(:email)")
    Optional<UserAccount> findForLogin(@Param("email") String email);

    /** Danh sách tài khoản của công ty, lọc theo email chứa {@code q} (không phân biệt hoa thường). */
    @Query("""
            select u from UserAccount u
            where u.companyId = :companyId
              and (:q = '' or lower(u.email) like lower(concat('%', :q, '%')))
            """)
    Page<UserAccount> search(@Param("companyId") Long companyId, @Param("q") String q, Pageable pageable);

    boolean existsByIdAndCompanyId(Long id, Long companyId);

    @EntityGraph(attributePaths = {"roles", "roles.permissions"})
    Optional<UserAccount> findWithRolesByIdAndCompanyId(Long id, Long companyId);

    /** Nạp tài khoản kèm vai trò và quyền để phát hành token. */
    @EntityGraph(attributePaths = {"roles", "roles.permissions"})
    @Query("select u from UserAccount u where u.id = :id")
    Optional<UserAccount> findWithRolesById(@Param("id") Long id);

    /** Phạm vi dữ liệu của mọi vai trò gán cho tài khoản (đọc thẳng từ CSDL, không chờ token làm mới). */
    @Query("select r.dataScope from UserAccount u join u.roles r where u.id = :userId and u.companyId = :companyId")
    List<DataScope> findDataScopes(@Param("userId") Long userId, @Param("companyId") Long companyId);

    /** Các tài khoản đang hoạt động trong {@code ids}; mã không thuộc công ty bị bỏ qua. */
    @Query("""
            select u.id from UserAccount u
            where u.companyId = :companyId and u.id in :ids
              and u.status = vn.sspack.hrm.platform.domain.auth.UserStatus.ACTIVE
            """)
    Set<Long> findActiveIds(@Param("companyId") Long companyId, @Param("ids") Collection<Long> ids);

    /** Mọi tài khoản đang hoạt động có vai trò {@code roleId} của công ty. */
    @Query("""
            select u.id from UserAccount u join u.roles r
            where u.companyId = :companyId and r.companyId = :companyId and r.id = :roleId
              and u.status = vn.sspack.hrm.platform.domain.auth.UserStatus.ACTIVE
            """)
    Set<Long> findActiveIdsByRole(@Param("companyId") Long companyId, @Param("roleId") Long roleId);

    List<UserAccount> findByCompanyIdAndIdIn(Long companyId, Collection<Long> ids);

    List<UserAccount> findByCompanyIdAndStatusOrderByEmail(Long companyId, UserStatus status);
}
