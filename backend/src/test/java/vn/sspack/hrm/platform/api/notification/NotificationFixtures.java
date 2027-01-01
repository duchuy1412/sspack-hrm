package vn.sspack.hrm.platform.api.notification;

import org.springframework.boot.test.context.TestComponent;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import vn.sspack.hrm.platform.application.notification.NotificationSender;
import vn.sspack.hrm.platform.application.notification.NotificationSender.Message;
import vn.sspack.hrm.platform.application.notification.NotificationType;
import vn.sspack.hrm.support.TestUsers;

/** Gửi thông báo như một module nghiệp vụ và đọc trạng thái email trong CSDL. */
@TestComponent
class NotificationFixtures {

    private final NotificationSender sender;
    private final TransactionTemplate tx;
    private final JdbcClient jdbc;

    NotificationFixtures(NotificationSender sender, TransactionTemplate tx, JdbcClient jdbc) {
        this.sender = sender;
        this.tx = tx;
        this.jdbc = jdbc;
    }

    record EmailState(String status, int attempts) {
    }

    long companyId() {
        return jdbc.sql("SELECT id FROM hrm.companies WHERE code = 'SSPACK'").query(Long.class).single();
    }

    Message message(TestUsers.Created user, String title) {
        return new Message(companyId(), user.id(), NotificationType.LEAVE_PENDING, title,
                "Phạm Văn Đức xin nghỉ <2> ngày", "/approvals");
    }

    long send(TestUsers.Created user, String title) {
        Message message = message(user, title);
        tx.executeWithoutResult(s -> sender.send(message));
        return jdbc.sql("SELECT max(id) FROM hrm.notifications WHERE user_id = :u")
                .param("u", user.id()).query(Long.class).single();
    }

    EmailState emailState(long id) {
        return jdbc.sql("SELECT email_status AS status, email_attempts AS attempts FROM hrm.notifications WHERE id = :id")
                .param("id", id).query(EmailState.class).single();
    }
}
