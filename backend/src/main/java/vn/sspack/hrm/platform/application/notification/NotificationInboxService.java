package vn.sspack.hrm.platform.application.notification;

import java.time.Clock;
import java.time.OffsetDateTime;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.sspack.hrm.platform.domain.notification.Notification;
import vn.sspack.hrm.platform.infrastructure.persistence.NotificationRepository;
import vn.sspack.hrm.shared.audit.NoAudit;
import vn.sspack.hrm.shared.config.ClockConfig;
import vn.sspack.hrm.shared.error.ApiException;

/** PLT-05: hộp thông báo của chính người đang đăng nhập. Thông báo của người khác coi như không tồn tại. */
@Service
public class NotificationInboxService {

    private static final String READ_STATE_REASON = "Trạng thái đã đọc là tiện ích cá nhân, không phải dữ liệu nghiệp vụ";

    private final NotificationRepository repository;
    private final Clock clock;

    public NotificationInboxService(NotificationRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    public record NotificationView(long id, String type, String title, String body, String link,
                                   OffsetDateTime readAt, OffsetDateTime createdAt) {
    }

    /** Mới nhất trước; bỏ qua {@code sort} của client. */
    @Transactional(readOnly = true)
    public Page<NotificationView> list(long userId, boolean unreadOnly, Pageable pageable) {
        return repository.findForUser(userId, unreadOnly,
                        PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()))
                .map(NotificationInboxService::toView);
    }

    @Transactional(readOnly = true)
    public long unreadCount(long userId) {
        return repository.countByUserIdAndReadAtIsNull(userId);
    }

    @Transactional
    @NoAudit(READ_STATE_REASON)
    public void markRead(long userId, long notificationId) {
        repository.findByIdAndUserId(notificationId, userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOTIFICATION_NOT_FOUND",
                        "Không tìm thấy thông báo."))
                .markRead(OffsetDateTime.now(clock));
    }

    @Transactional
    @NoAudit(READ_STATE_REASON)
    public void markAllRead(long userId) {
        repository.markAllRead(userId, OffsetDateTime.now(clock));
    }

    private static NotificationView toView(Notification n) {
        return new NotificationView(n.getId(), n.getType(), n.getTitle(), n.getBody(), n.getLink(),
                atVietnam(n.getReadAt()), atVietnam(n.getCreatedAt()));
    }

    private static OffsetDateTime atVietnam(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(ClockConfig.ZONE).toOffsetDateTime();
    }
}
