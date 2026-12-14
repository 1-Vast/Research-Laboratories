package com.labflow.shared.redis;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import redis.clients.jedis.JedisPooled;
import redis.clients.jedis.exceptions.JedisException;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/** Optional Redis operations. Each caller owns its fallback and remains usable without a server. */
public class RedisAccess {
    private static final Logger log = LoggerFactory.getLogger(RedisAccess.class);
    private final JedisPooled client;
    private final String prefix;
    private final AtomicBoolean unavailable = new AtomicBoolean();

    public RedisAccess(JedisPooled client, String prefix) {
        this.client = client;
        this.prefix = prefix;
    }

    public String key(String suffix) {
        return prefix + ":" + suffix;
    }

    public <T> Optional<T> execute(Function<JedisPooled, T> action) {
        if (client == null) return Optional.empty();
        try {
            T result = action.apply(client);
            if (unavailable.getAndSet(false)) log.info("Redis connection restored");
            return Optional.ofNullable(result);
        } catch (JedisException ex) {
            if (!unavailable.getAndSet(true)) {
                log.warn("Redis unavailable ({}), using fallback", ex.getClass().getSimpleName());
            }
            return Optional.empty();
        }
    }
}
