package vn.sspack.hrm.platform.api.notification;

import org.mapstruct.Mapper;

import vn.sspack.hrm.platform.api.notification.NotificationController.NotificationResponse;
import vn.sspack.hrm.platform.application.notification.NotificationInboxService.NotificationView;

@Mapper
public interface NotificationApiMapper {

    NotificationResponse toResponse(NotificationView view);
}
