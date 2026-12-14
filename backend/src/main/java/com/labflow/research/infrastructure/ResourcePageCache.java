package com.labflow.research.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.labflow.research.domain.LabResource;
import com.labflow.research.domain.ResourceCategory;
import com.labflow.shared.api.PageResult;
import com.labflow.shared.api.SortSpec;
import com.labflow.shared.redis.RedisAccess;
import com.labflow.shared.security.TokenHashing;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import redis.clients.jedis.JedisPooled;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/** 只缓存已通过实验室范围校验的资源列表。预约与审批始终读取数据库中的资源。 */
@Component
public class ResourcePageCache {
    private static final long TTL_SECONDS = 60;
    private static final TypeReference<PageResult<Snapshot>> PAGE_TYPE = new TypeReference<>() {};

    private final RedisAccess redis;
    private final ObjectMapper json;
    private final AtomicReference<Object> pendingInvalidation = new AtomicReference<>();

    public ResourcePageCache(RedisAccess redis, ObjectMapper json) {
        this.redis = redis;
        this.json = json;
    }

    public PageResult<LabResource> read(List<Long> memberLabIds, Long labId, Boolean enabled, String keyword,
                                        int page, int size, SortSpec sort, Supplier<PageResult<LabResource>> source) {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && !TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            return source.get();
        }

        // 回填也使用查询前取得的代号。并发写事务提交后，慢查询只能回填到已失效的旧代。
        String generation = redis.execute(this::generation).orElse(null);
        if (generation == null) return source.get();

        List<Long> scope = labId == null ? memberLabIds.stream().sorted().toList() : List.of(labId);
        String term = keyword == null || keyword.isBlank() ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        String hash = TokenHashing.sha256Hex(scope + "|" + labId + "|" + enabled + "|" + page + "|" + size
                + "|" + sort + "|" + term);
        String key = redis.key("resources:page:" + generation + ":" + hash);
        String payload = redis.execute(client -> client.get(key)).orElse(null);
        if (payload != null) {
            try {
                PageResult<Snapshot> hit = json.readValue(payload, PAGE_TYPE);
                if (hit != null && hit.page() == page && hit.size() == size && hit.items() != null
                        && hit.items().size() <= size && hit.total() >= hit.items().size()
                        && hit.items().stream().allMatch(item -> item != null && item.validFor(scope, enabled))) {
                    return hit.map(Snapshot::restore);
                }
            } catch (JsonProcessingException ignored) {
                // 格式不兼容或值损坏时回源，由下面的写入覆盖旧值。
            }
        }

        PageResult<LabResource> result = source.get();
        try {
            String encoded = json.writeValueAsString(result.map(Snapshot::of));
            redis.execute(client -> client.setex(key, TTL_SECONDS, encoded));
        } catch (JsonProcessingException ignored) {
            // 缓存序列化失败不应影响数据库查询结果。
        }
        return result;
    }

    public void invalidateAfterCommit() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            invalidate();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                invalidate();
            }
        });
    }

    private void invalidate() {
        pendingInvalidation.set(new Object());
        redis.execute(this::generation);
    }

    private String generation(JedisPooled client) {
        String key = redis.key("resources:generation");
        // 故障期间保留标记，下次读前再失效。不能清除并发提交设置的新标记。
        Object pending = pendingInvalidation.get();
        if (pending != null) {
            String next = UUID.randomUUID().toString();
            client.set(key, next);
            pendingInvalidation.compareAndSet(pending, null);
            return next;
        }
        String current = client.get(key);
        if (current != null) return current;
        String initial = UUID.randomUUID().toString();
        return client.setnx(key, initial) == 1L ? initial : client.get(key);
    }

    private record Snapshot(Long id, Long labId, String name, ResourceCategory category, String description,
                            Boolean enabled, Long createdBy, Integer version, Instant createdAt, Instant updatedAt) {
        static Snapshot of(LabResource resource) {
            return new Snapshot(resource.id(), resource.labId(), resource.name(), resource.category(),
                    resource.description(), resource.enabled(), resource.createdBy(), resource.version(),
                    resource.createdAt(), resource.updatedAt());
        }

        boolean validFor(List<Long> scope, Boolean filter) {
            return labId != null && scope.contains(labId) && id != null && name != null && category != null
                    && enabled != null && (filter == null || filter.equals(enabled))
                    && createdBy != null && version != null && createdAt != null && updatedAt != null;
        }

        LabResource restore() {
            return LabResource.restore(id, labId, name, category, description, enabled, createdBy, version,
                    createdAt, updatedAt);
        }
    }
}
