package com.labflow.shared.redis;

import org.apache.commons.pool2.impl.GenericObjectPoolConfig;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import redis.clients.jedis.Connection;
import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.JedisPooled;

import java.time.Duration;

@Configuration(proxyBeanMethods = false)
public class RedisConfig {
    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(name = "labflow.redis.enabled", havingValue = "true")
    JedisPooled redisClient(@Value("${labflow.redis.host}") String host,
                            @Value("${labflow.redis.port}") int port,
                            @Value("${labflow.redis.password}") String password) {
        var config = DefaultJedisClientConfig.builder().connectionTimeoutMillis(300).socketTimeoutMillis(500);
        if (!password.isBlank()) config.password(password);
        var pool = new GenericObjectPoolConfig<Connection>();
        pool.setMaxTotal(16);
        pool.setMaxWait(Duration.ofMillis(200));
        return new JedisPooled(new HostAndPort(host, port), config.build(), pool);
    }

    @Bean
    RedisAccess redisAccess(ObjectProvider<JedisPooled> client, @Value("${labflow.redis.prefix}") String prefix) {
        if (!prefix.matches("[A-Za-z0-9:_-]{1,80}")) {
            throw new IllegalArgumentException("Redis prefix must be 1-80 letters, digits, colons, hyphens or underscores");
        }
        return new RedisAccess(client.getIfAvailable(), prefix);
    }
}
