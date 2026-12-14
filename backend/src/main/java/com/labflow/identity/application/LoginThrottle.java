package com.labflow.identity.application;

import com.labflow.identity.domain.Usernames;
import com.labflow.shared.error.BusinessException;
import com.labflow.shared.error.ErrorCode;
import com.labflow.shared.redis.RedisAccess;
import com.labflow.shared.security.TokenHashing;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 按规范化用户名和来源 IP 共享固定窗口。Redis 不可用时，保留本实例的失败次数。
 * 登录成功清零，连续失败不会延长窗口。
 */
@Component
public class LoginThrottle {

    static final int MAX_FAILURES = 5;
    static final Duration WINDOW = Duration.ofMinutes(10);
    private static final String INCREMENT = """
            local count = redis.call('INCR', KEYS[1])
            if count == 1 then
                redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            return count
            """;

    private final Clock clock;
    private final RedisAccess redis;
    private final int maxFailures;
    private final Duration window;
    private final Map<String, AttemptWindow> windows = new ConcurrentHashMap<>();

    public LoginThrottle(Clock clock) {
        this(clock, new RedisAccess(null, "labflow"), MAX_FAILURES, WINDOW);
    }

    @Autowired
    public LoginThrottle(Clock clock, RedisAccess redis,
                         @Value("${labflow.login.max-failures:5}") int maxFailures,
                         @Value("${labflow.login.window:10m}") Duration window) {
        if (maxFailures <= 0 || window.toMillis() < 1) {
            throw new IllegalArgumentException("登录失败次数和窗口毫秒数必须大于零");
        }
        this.clock = clock;
        this.redis = redis;
        this.maxFailures = maxFailures;
        this.window = window;
    }

    public void checkAllowed(String username, String clientIp) {
        String key = key(username, clientIp);
        if (failures(key) >= maxFailures) {
            throw new BusinessException(ErrorCode.RATE_LIMITED, "登录失败次数过多，请稍后再试");
        }
    }

    private long failures(String key) {
        Optional<Long> shared = redis.execute(client -> {
            String count = client.get(key);
            try {
                return count == null ? 0L : Long.parseLong(count);
            } catch (NumberFormatException malformed) {
                return null;
            }
        });
        // 其他实例成功登录后会删除共享键，须区分计数已归零和 Redis 不可用。
        if (shared.isPresent()) {
            return shared.get();
        }
        AttemptWindow local = windows.get(key);
        return local != null && local.resetAt().isAfter(clock.instant()) ? local.failures() : 0;
    }

    public void recordFailure(String username, String clientIp) {
        Instant now = Instant.now(clock);
        String key = key(username, clientIp);
        // 即使共享计数可用也保留本机记录，避免故障切换时从零开始。
        windows.compute(key, (ignored, current) -> {
            if (current == null || !current.resetAt().isAfter(now)) {
                return new AttemptWindow(now.plus(window), 1);
            }
            return new AttemptWindow(current.resetAt(), current.failures() + 1);
        });
        redis.execute(client -> client.eval(INCREMENT, List.of(key), List.of(Long.toString(window.toMillis()))));
    }

    public void reset(String username, String clientIp) {
        String key = key(username, clientIp);
        windows.remove(key);
        redis.execute(client -> client.del(key));
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void evictExpired() {
        Instant now = Instant.now(clock);
        windows.entrySet().removeIf(entry -> !entry.getValue().resetAt().isAfter(now));
    }

    public int trackedKeys() {
        return windows.size();
    }

    private String key(String username, String clientIp) {
        String source = Objects.toString(Usernames.normalize(username), "") + "|" + Objects.toString(clientIp, "");
        return redis.key("rl:login:" + TokenHashing.sha256Hex(source));
    }

    record AttemptWindow(Instant resetAt, int failures) {
    }
}
