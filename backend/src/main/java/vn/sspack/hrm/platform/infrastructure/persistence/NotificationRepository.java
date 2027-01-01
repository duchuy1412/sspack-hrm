package vn.sspack.hrm.platform.infrastructure.persistence;

import java.time.OffsetDateTime;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import vn.sspack.hrm.platform.domain.notification.Notification;

/** Thông báo của từng người dùng; mọi truy vấn đều lọc theo {@code userId} của người đang đăng nhập. */
public interface NotificationRepository extends JpaRepository<Notification, Long> {

    /** Mới nhất trước. */
    @Query("""
            select n from Notification n
            where n.userId = :userId and (:unreadOnly = false or n.readAt is null)
            order by n.createdAt desc, n.id desc
            """)
    Page<Notification> findForUser(@Param("userId") long userId, @Param("unreadOnly") boolean unreadOnly,
                                   Pageable pageable);

    long countByUserIdAndReadAtIsNull(long userId);

    Optional<Notification> findByIdAndUserId(long id, long userId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Notification n set n.readAt = :now where n.userId = :userId and n.readAt is null")
    int markAllRead(@Param("userId") long userId, @Param("now") OffsetDateTime now);
}
