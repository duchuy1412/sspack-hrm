package vn.sspack.hrm.platform.application.notification;

import java.time.Duration;
import java.util.List;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import vn.sspack.hrm.platform.domain.notification.EmailRetryPolicy;

/**
 * Cấu hình email thông báo (PLT-05), tiền tố {@code hrm.notification.email}.
 *
 * @param enabled        tắt thì chỉ còn thông báo trong ứng dụng, không kết nối Kafka hay SMTP
 * @param requeueAfter   chờ bao lâu từ lần đưa vào Kafka trước khi đưa lại
 * @param lease          consumer giữ email tối đa bao lâu
 * @param retryDelays    khoảng chờ giữa các lần gửi khi SMTP lỗi
 */
@Validated
@ConfigurationProperties("hrm.notification.email")
public record NotificationEmailProperties(
        boolean enabled,
        @NotBlank String from,
        @NotBlank String topic,
        @NotNull Duration sweepInterval,
        @Min(1) int sweepBatchSize,
        @NotNull Duration requeueAfter,
        @NotNull Duration lease,
        @NotNull List<Duration> retryDelays) {

    public EmailRetryPolicy retryPolicy() {
        return new EmailRetryPolicy(retryDelays);
    }
}
