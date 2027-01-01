package vn.sspack.hrm.platform.domain.notification;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * Giãn cách giữa các lần gửi lại khi SMTP lỗi. Danh sách có n khoảng chờ nghĩa là tối đa n + 1 lần gửi.
 */
public record EmailRetryPolicy(List<Duration> delays) {

    public EmailRetryPolicy {
        delays = List.copyOf(delays);
    }

    public int maxAttempts() {
        return delays.size() + 1;
    }

    /** Khoảng chờ sau lần gửi thứ {@code attempts} bị lỗi; rỗng nếu đã hết lượt. */
    public Optional<Duration> delayAfter(int attempts) {
        if (attempts < 1) {
            throw new IllegalArgumentException("Số lần gửi phải từ 1: " + attempts);
        }
        return attempts < maxAttempts() ? Optional.of(delays.get(attempts - 1)) : Optional.empty();
    }
}
