package vn.sspack.hrm.platform.domain.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;

class EmailRetryPolicyTest {

    final EmailRetryPolicy policy = new EmailRetryPolicy(List.of(Duration.ofMinutes(1), Duration.ofMinutes(5)));

    @Test
    void waitsLongerAfterEachFailureThenGivesUp() {
        assertThat(policy.maxAttempts()).isEqualTo(3);
        assertThat(policy.delayAfter(1)).contains(Duration.ofMinutes(1));
        assertThat(policy.delayAfter(2)).contains(Duration.ofMinutes(5));
        assertThat(policy.delayAfter(3)).isEmpty();
        assertThat(policy.delayAfter(9)).isEmpty();
    }

    @Test
    void noDelaysMeansSingleAttempt() {
        assertThat(new EmailRetryPolicy(List.of()).delayAfter(1)).isEmpty();
    }

    @Test
    void attemptsStartAtOne() {
        assertThatIllegalArgumentException().isThrownBy(() -> policy.delayAfter(0));
    }
}
