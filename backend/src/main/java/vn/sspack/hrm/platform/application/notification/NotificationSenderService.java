package vn.sspack.hrm.platform.application.notification;

import java.time.Clock;
import java.time.OffsetDateTime;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import vn.sspack.hrm.platform.domain.notification.Notification;
import vn.sspack.hrm.platform.infrastructure.persistence.NotificationRepository;
import vn.sspack.hrm.platform.infrastructure.persistence.UserAccountRepository;
import vn.sspack.hrm.shared.audit.NoAudit;

/**
 * PLT-05: lưu thông báo trong transaction của nơi gọi. Email đi sau khi commit: {@link EmailDispatcher} đưa id
 * vào Kafka, {@link EmailDeliveryService} gửi, {@link EmailSweeper} đưa lại những gì thất lạc.
 */
@Service
class NotificationSenderService implements NotificationSender {

    private final NotificationRepository notifications;
    private final UserAccountRepository users;
    private final NotificationEmailProperties emailProperties;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    NotificationSenderService(NotificationRepository notifications, UserAccountRepository users,
                              NotificationEmailProperties emailProperties, ApplicationEventPublisher events,
                              Clock clock) {
        this.notifications = notifications;
        this.users = users;
        this.emailProperties = emailProperties;
        this.events = events;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    @NoAudit("Thông báo là hệ quả của thao tác nghiệp vụ; nơi gọi đã ghi audit cho chính thao tác đó")
    public void send(Message message) {
        if (!users.existsByIdAndCompanyId(message.recipientUserId(), message.companyId())) {
            throw new IllegalArgumentException("Người nhận thông báo không thuộc công ty: user "
                    + message.recipientUserId());
        }
        Notification notification = Notification.create(message.recipientUserId(), message.type().name(),
                message.title(), message.body(), message.link(), OffsetDateTime.now(clock));
        if (emailProperties.enabled()) {
            notification.requestEmail(emailProperties.requeueAfter());
        }
        notifications.save(notification);
        if (emailProperties.enabled()) {
            events.publishEvent(new NotificationCreated(notification.getId()));
        }
    }
}
