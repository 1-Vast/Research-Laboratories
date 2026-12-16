package com.labflow.identity.application;

import com.labflow.shared.error.BusinessException;
import com.labflow.shared.error.ErrorCode;
import com.labflow.shared.redis.RedisAccess;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import redis.clients.jedis.JedisPooled;
import redis.clients.jedis.exceptions.JedisConnectionException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("登录失败限流")
class LoginThrottleTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
    private final LoginThrottle throttle = new LoginThrottle(clock);

    @Test
    @DisplayName("窗口内失败达到阈值后拒绝登录")
    void blocksAfterThreshold() {
        for (int i = 0; i < LoginThrottle.MAX_FAILURES; i++) {
            throttle.recordFailure("alice", "10.0.0.1");
        }
        assertThatThrownBy(() -> throttle.checkAllowed("alice", "10.0.0.1"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).code())
                .isEqualTo(ErrorCode.RATE_LIMITED);
    }

    @Test
    @DisplayName("不同用户或不同来源互不影响")
    void isolatesByUsernameAndIp() {
        for (int i = 0; i < LoginThrottle.MAX_FAILURES; i++) {
            throttle.recordFailure("alice", "10.0.0.1");
        }
        assertThatCode(() -> throttle.checkAllowed("alice", "10.0.0.2")).doesNotThrowAnyException();
        assertThatCode(() -> throttle.checkAllowed("bob", "10.0.0.1")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("成功登录清零计数")
    void resetClearsFailures() {
        for (int i = 0; i < LoginThrottle.MAX_FAILURES; i++) {
            throttle.recordFailure("alice", "10.0.0.1");
        }
        throttle.reset("alice", "10.0.0.1");
        assertThatCode(() -> throttle.checkAllowed("alice", "10.0.0.1")).doesNotThrowAnyException();
        assertThat(throttle.trackedKeys()).isZero();
    }

    @Test
    @DisplayName("窗口过期后重新允许尝试")
    void allowsAgainAfterWindow() {
        for (int i = 0; i < LoginThrottle.MAX_FAILURES; i++) {
            throttle.recordFailure("alice", "10.0.0.1");
        }
        clock.advance(LoginThrottle.WINDOW.plusMinutes(1));
        assertThatCode(() -> throttle.checkAllowed("alice", "10.0.0.1")).doesNotThrowAnyException();

        throttle.recordFailure("alice", "10.0.0.1");
        assertThatCode(() -> throttle.checkAllowed("alice", "10.0.0.1")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("过期窗口可被清理，避免内存增长")
    void evictsExpiredWindows() {
        throttle.recordFailure("alice", "10.0.0.1");
        assertThat(throttle.trackedKeys()).isEqualTo(1);

        clock.advance(Duration.ofMinutes(11));
        throttle.evictExpired();
        assertThat(throttle.trackedKeys()).isZero();
    }

    @Test
    void instancesShareFailuresAndSuccessfulLoginResetsTheCounter() {
        JedisPooled client = mock(JedisPooled.class);
        RedisAccess access = new RedisAccess(client, "test");
        Map<String, Long> counts = new HashMap<>();
        when(client.get(anyString())).thenAnswer(call -> {
            Long count = counts.get(call.getArgument(0));
            return count == null ? null : count.toString();
        });
        when(client.eval(anyString(), anyList(), eq(List.of("30000")))).thenAnswer(call -> {
            List<String> keys = call.getArgument(1);
            return counts.merge(keys.get(0), 1L, Long::sum);
        });
        when(client.del(anyString())).thenAnswer(call -> counts.remove(call.getArgument(0)) == null ? 0L : 1L);

        LoginThrottle first = new LoginThrottle(clock, access, 2, Duration.ofSeconds(30));
        LoginThrottle second = new LoginThrottle(clock, access, 2, Duration.ofSeconds(30));
        first.recordFailure(" Alice ", "10.0.0.1");
        second.recordFailure("alice", "10.0.0.1");
        assertThat(counts).hasSize(1);
        String key = counts.keySet().iterator().next();
        assertThat(key).matches("test:rl:login:[0-9a-f]{64}");
        assertThatThrownBy(() -> first.checkAllowed("alice", "10.0.0.1"))
                .isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.code()).isEqualTo(ErrorCode.RATE_LIMITED));
        first.checkAllowed("alice", "10.0.0.2");
        second.reset("alice", "10.0.0.1");
        verify(client).del(key);
        first.checkAllowed("alice", "10.0.0.1");
    }

    @Test
    void localWindowCoversRedisOutageWithoutExtendingTheDeadline() {
        JedisPooled client = mock(JedisPooled.class);
        when(client.get(anyString())).thenThrow(new JedisConnectionException("offline"));
        when(client.eval(anyString(), anyList(), anyList())).thenThrow(new JedisConnectionException("offline"));
        var local = new LoginThrottle(clock, new RedisAccess(client, "test"), 2, Duration.ofSeconds(30));
        local.recordFailure("alice", "10.0.0.1");
        clock.advance(Duration.ofSeconds(29));
        local.recordFailure("alice", "10.0.0.1");
        assertThatThrownBy(() -> local.checkAllowed("alice", "10.0.0.1"))
                .isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.code()).isEqualTo(ErrorCode.RATE_LIMITED));
        clock.advance(Duration.ofSeconds(1));
        local.checkAllowed("alice", "10.0.0.1");
        local.evictExpired();
        assertThat(local.trackedKeys()).isZero();
    }

    @Test
    void rejectsNonPositiveLimitsAtStartup() {
        RedisAccess disabled = new RedisAccess(null, "test");
        assertThatThrownBy(() -> new LoginThrottle(clock, disabled, 0, Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LoginThrottle(clock, disabled, 1, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /** 可推进的时钟，用于验证固定窗口过期行为。 */
    static final class MutableClock extends Clock {

        private Instant instant;

        MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
