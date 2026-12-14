package com.labflow;

import com.labflow.identity.application.LoginThrottle;
import com.labflow.research.application.ResourceService;
import com.labflow.research.application.command.CreateResourceCommand;
import com.labflow.research.domain.ResourceCategory;
import com.labflow.research.domain.repository.ResourceRepository;
import com.labflow.shared.error.BusinessException;
import com.labflow.shared.error.ErrorCode;
import com.labflow.shared.redis.RedisAccess;
import com.labflow.support.ApiTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;
import redis.clients.jedis.JedisPooled;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.verify;

/** Explicit integration suite. Use a disposable, local Redis instance. */
class RedisIntegrationIT extends ApiTestSupport {
    private static final String PREFIX = "labflow:test:" + UUID.randomUUID();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("labflow.redis.enabled", () -> true);
        registry.add("labflow.redis.host", () -> "127.0.0.1");
        registry.add("labflow.redis.port", () -> Integer.getInteger("redis.test.port", 6379));
        registry.add("labflow.redis.prefix", () -> PREFIX);
        registry.add("spring.datasource.url", () ->
                "jdbc:h2:mem:redis_it;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;DEFAULT_NULL_ORDERING=HIGH");
    }

    @Autowired JedisPooled client;
    @Autowired RedisAccess redis;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate transactions;
    @Autowired ResourceService resources;
    @Autowired LoginThrottle first;
    @MockitoSpyBean ResourceRepository repository;

    @AfterEach
    void cleanOwnKeys() {
        client.keys(PREFIX + ":*").forEach(key -> client.del(key));
    }

    @Test
    void committedMutationRefreshesPagesAndMembershipIsAlwaysChecked() {
        Long pi = jdbc.queryForObject("select id from users where username='pi'", Long.class);
        Long member = jdbc.queryForObject("select id from users where username='researcher_a'", Long.class);
        Long lab = jdbc.queryForObject("select id from labs where code='LAB-A'", Long.class);
        var command = new CreateResourceCommand(lab, "redis-test-gpu", ResourceCategory.GPU, "test");
        var saved = resources.create(command, pi);
        var page = resources.list(member, lab, true, command.name(), 1, 10, null);
        var hit = resources.list(member, lab, true, command.name(), 1, 10, null);
        assertThat(hit.items()).hasSize(1);
        assertThat(hit.items().get(0)).usingRecursiveComparison().isEqualTo(page.items().get(0));
        verify(repository).search(anyList(), eq(lab), eq(true), eq(command.name()), eq(1), eq(10), any());
        var keys = client.keys(redis.key("resources:page:*"));
        assertThat(keys).hasSize(1);
        assertThat(client.ttl(keys.iterator().next())).isBetween(1L, 60L);

        String key = redis.key("resources:generation");
        String initial = client.get(key);
        transactions.executeWithoutResult(tx -> {
            resources.changeEnabled(saved.id(), false, saved.version(), pi);
            tx.setRollbackOnly();
        });
        assertThat(client.get(key)).isEqualTo(initial);
        resources.changeEnabled(saved.id(), false, saved.version(), pi);
        assertThat(client.get(key)).isNotEqualTo(initial);
        assertThat(resources.list(member, lab, true, command.name(), 1, 10, null).items()).isEmpty();
        jdbc.update("delete from lab_members where lab_id=? and user_id=?", lab, member);
        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> resources.list(member, lab, true, command.name(), 1, 10, null))
                .satisfies(ex -> assertThat(ex.code()).isEqualTo(ErrorCode.LAB_SCOPE_FORBIDDEN));
    }

    @Test
    void twoLimitersShareOneExpiringCounterAndReset() {
        var second = new LoginThrottle(Clock.systemUTC(), redis, 5, Duration.ofMinutes(10));
        String ip = "192.0.2.1";
        for (int i = 0; i < 5; i++) {
            (i % 2 == 0 ? first : second).recordFailure(" DemoUser ", ip);
        }
        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> second.checkAllowed("demouser", ip))
                .satisfies(ex -> assertThat(ex.code()).isEqualTo(ErrorCode.RATE_LIMITED));
        var keys = client.keys(redis.key("rl:login:*"));
        assertThat(keys).hasSize(1);
        String key = keys.iterator().next();
        assertThat(key).doesNotContain(ip, "demouser");
        assertThat(client.get(key)).isEqualTo("5");
        assertThat(client.ttl(key)).isBetween(1L, 600L);
        first.reset("demouser", ip);
        second.checkAllowed("demouser", ip);
        assertThat(client.exists(key)).isFalse();
    }
}
