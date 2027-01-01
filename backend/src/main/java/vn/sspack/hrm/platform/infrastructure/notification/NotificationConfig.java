package vn.sspack.hrm.platform.infrastructure.notification;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import vn.sspack.hrm.platform.application.notification.AppProperties;
import vn.sspack.hrm.platform.application.notification.NotificationEmailProperties;

@Configuration
@EnableScheduling
@EnableConfigurationProperties({NotificationEmailProperties.class, AppProperties.class})
class NotificationConfig {
}
