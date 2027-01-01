package vn.sspack.hrm.platform.application.notification;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Địa chỉ giao diện người dùng, để ghép link tuyệt đối trong email. */
@Validated
@ConfigurationProperties("hrm.app")
public record AppProperties(
        @NotNull @Pattern(regexp = "https?://[^\\s?#]+", message = "phải là địa chỉ http(s)") String baseUrl) {

    /** Ghép đường dẫn trong ứng dụng (bắt đầu bằng "/") thành link tuyệt đối. */
    public String absoluteUrl(String path) {
        return baseUrl.replaceAll("/+$", "") + path;
    }
}
