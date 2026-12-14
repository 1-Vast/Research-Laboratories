package com.labflow.shared.redis;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import redis.clients.jedis.JedisPooled;
import redis.clients.jedis.exceptions.JedisConnectionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RedisConfigTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(RedisConfig.class)
            .withPropertyValues("labflow.redis.prefix=test:v1");

    @Test
    void defaultConfigurationDoesNotOpenConnections() {
        context.run(ctx -> {
            assertThat(ctx).doesNotHaveBean(JedisPooled.class);
            assertThat(ctx.getBean(RedisAccess.class).execute(JedisPooled::ping)).isEmpty();
        });
    }

    @Test
    void rejectsAmbiguousNamespace() {
        context.withPropertyValues("labflow.redis.prefix=bad*prefix")
                .run(ctx -> assertThat(ctx.getStartupFailure()).hasRootCauseInstanceOf(IllegalArgumentException.class));
    }

    @Test
    void clientRecoversAfterFailureAndDoesNotHideProgrammingErrors() {
        context.withPropertyValues("labflow.redis.enabled=true", "labflow.redis.host=127.0.0.1",
                "labflow.redis.port=6379", "labflow.redis.password=test-only").run(ctx -> {
            RedisAccess access = ctx.getBean(RedisAccess.class);
            assertThat(access.key("catalog")).isEqualTo("test:v1:catalog");
            assertThat(access.execute(c -> { throw new JedisConnectionException("offline"); })).isEmpty();
            assertThat(access.execute(c -> "available")).contains("available");
            assertThatThrownBy(() -> access.execute(c -> { throw new IllegalStateException(); }))
                    .isInstanceOf(IllegalStateException.class);
        });
    }
}
