package com.labflow.research.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.labflow.research.application.command.CreateResourceCommand;
import com.labflow.research.application.command.UpdateResourceCommand;
import com.labflow.research.domain.LabResource;
import com.labflow.research.domain.ResourceCategory;
import com.labflow.research.domain.repository.BookingRepository;
import com.labflow.research.domain.repository.LabScopeRepository;
import com.labflow.research.domain.repository.ResourceRepository;
import com.labflow.research.infrastructure.ResourcePageCache;
import com.labflow.shared.api.PageResult;
import com.labflow.shared.audit.AuditRecorder;
import com.labflow.shared.error.BusinessException;
import com.labflow.shared.redis.RedisAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import redis.clients.jedis.JedisPooled;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ResourcePageCacheTest {
    private static final String GENERATION = "test:resources:generation";
    private final RedisAccess redis = mock(RedisAccess.class);
    private final JedisPooled client = mock(JedisPooled.class);
    private final Map<String, String> values = new HashMap<>();
    private final LabScopeRepository scope = mock(LabScopeRepository.class);
    private final ResourceRepository resources = mock(ResourceRepository.class);
    private final ResourcePageCache cache = new ResourcePageCache(redis, new ObjectMapper().findAndRegisterModules());
    private final ResourceService service = new ResourceService(resources, mock(BookingRepository.class),
            scope, Clock.systemUTC(), mock(AuditRecorder.class), cache);
    private boolean available = true;

    @BeforeEach
    void prepare() {
        when(redis.key(anyString())).thenAnswer(call -> "test:" + call.getArgument(0));
        when(redis.execute(any())).thenAnswer(call -> {
            Function<JedisPooled, ?> action = call.getArgument(0);
            return available ? Optional.ofNullable(action.apply(client)) : Optional.empty();
        });
        when(client.get(anyString())).thenAnswer(call -> values.get(call.getArgument(0)));
        when(client.setnx(anyString(), anyString())).thenAnswer(call ->
                values.putIfAbsent(call.getArgument(0), call.getArgument(1)) == null ? 1L : 0L);
        when(client.set(anyString(), anyString())).thenAnswer(call -> {
            values.put(call.getArgument(0), call.getArgument(1));
            return "OK";
        });
        when(client.setex(anyString(), eq(60L), anyString())).thenAnswer(call -> {
            values.put(call.getArgument(0), call.getArgument(2));
            return "OK";
        });
        when(scope.findMemberLabIds(1L)).thenReturn(List.of(7L));
        when(resources.search(anyList(), any(), any(), any(), anyInt(), anyInt(), any()))
                .thenAnswer(call -> PageResult.of(List.of(resource("GPU")), 1L, call.getArgument(4), call.getArgument(5)));
    }

    private LabResource resource(String name) {
        return LabResource.restore(8L, 7L, name, ResourceCategory.GPU, null, true, 2L, 3,
                Instant.EPOCH, Instant.EPOCH.plusSeconds(7));
    }

    private PageResult<LabResource> list() {
        return service.list(1L, 7L, null, null, 1, 10, null);
    }

    @Test
    void revalidatesScopeBeforeEveryReadAndUsesOneMinuteTtl() {
        list();
        var hit = list().items().get(0);
        assertThat(hit.name()).isEqualTo("GPU");
        assertThat(hit.version()).isEqualTo(3);
        assertThat(hit.updatedAt()).isEqualTo(Instant.EPOCH.plusSeconds(7));
        verify(client).setex(startsWith("test:resources:page:"), eq(60L), anyString());
        verify(resources).search(anyList(), any(), any(), any(), anyInt(), anyInt(), any());
        clearInvocations(redis);
        when(scope.findMemberLabIds(1L)).thenReturn(List.of());
        assertThatThrownBy(this::list).isInstanceOf(BusinessException.class);
        assertThat(service.list(1L, null, null, null, 1, 10, null).items()).isEmpty();
        verifyNoInteractions(redis);
    }

    @Test
    void separatesAuthorizedScopesFiltersSortAndPages() {
        when(scope.findMemberLabIds(2L)).thenReturn(List.of(7L, 9L));
        when(scope.findMemberLabIds(3L)).thenReturn(List.of(9L, 7L));
        service.list(1L, null, null, null, 1, 10, null);
        service.list(2L, null, null, null, 1, 10, null);
        service.list(3L, null, null, null, 1, 10, null);
        service.list(2L, 7L, null, null, 1, 10, null);
        service.list(2L, 7L, true, null, 1, 10, null);
        service.list(2L, 7L, null, "GPU", 1, 10, null);
        service.list(2L, 7L, null, null, 2, 10, null);
        service.list(2L, 7L, null, null, 1, 20, null);
        service.list(2L, 7L, null, null, 1, 10, "name,desc");
        verify(resources, times(8)).search(anyList(), any(), any(), any(), anyInt(), anyInt(), any());
        assertThat(values.keySet()).noneMatch(key -> key.contains("GPU"));
    }

    @Test
    void corruptOrOutOfScopeEntriesAreNeverServed() {
        list();
        String key = values.keySet().stream().filter(k -> !k.equals(GENERATION)).findFirst().orElseThrow();
        values.put(key, "not JSON");
        assertThat(list().items().get(0).labId()).isEqualTo(7L);
        values.put(key, values.get(key).replace("\"labId\":7", "\"labId\":9"));
        assertThat(list().items().get(0).labId()).isEqualTo(7L);
        verify(resources, times(3)).search(anyList(), any(), any(), any(), anyInt(), anyInt(), any());
    }

    @Test
    void onlyCommittedMutationsInvalidateTheCatalog() {
        when(scope.isPi(7L, 1L)).thenReturn(true);
        when(scope.existsEnabled(7L)).thenReturn(true);
        when(resources.findByIdForUpdate(8L)).thenAnswer(call -> Optional.of(resource("GPU")));
        when(resources.save(any())).thenReturn(resource("new"));
        list();
        String generation = values.get(GENERATION);
        var create = new CreateResourceCommand(7L, "new", ResourceCategory.GPU, null);
        TransactionSynchronizationManager.initSynchronization();
        try {
            service.create(create, 1L);
            assertThat(values.get(GENERATION)).isEqualTo(generation);
            assertThat(TransactionSynchronizationManager.getSynchronizations()).hasSize(1);
            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
        assertThat(values.get(GENERATION)).isNotEqualTo(generation);
        service.update(8L, new UpdateResourceCommand("new", ResourceCategory.GPU, null, 3), 1L);
        service.changeEnabled(8L, false, 3, 1L);
        verify(client, times(3)).set(eq(GENERATION), anyString());
    }

    @Test
    void writeTransactionBypassesCacheAndRollbackPreservesCurrentPages() {
        list();
        String generation = values.get(GENERATION);
        clearInvocations(redis);
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            cache.invalidateAfterCommit();
            list();
            TransactionSynchronizationManager.getSynchronizations().forEach(sync ->
                    sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
            verifyNoInteractions(redis);
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
            TransactionSynchronizationManager.clearSynchronization();
        }
        list();
        assertThat(values.get(GENERATION)).isEqualTo(generation);
        verify(resources, times(2)).search(anyList(), any(), any(), any(), anyInt(), anyInt(), any());
    }

    @Test
    void lateReadCannotOverwriteNewGeneration() {
        when(resources.search(anyList(), any(), any(), any(), anyInt(), anyInt(), any()))
                .thenAnswer(call -> {
                    cache.invalidateAfterCommit();
                    return PageResult.of(List.of(resource("old")), 1, 1, 10);
                })
                .thenReturn(PageResult.of(List.of(resource("new")), 1, 1, 10));
        assertThat(list().items().get(0).name()).isEqualTo("old");
        assertThat(list().items().get(0).name()).isEqualTo("new");
    }

    @Test
    void retriesInvalidationAfterOutageBeforeTrustingRedisAgain() {
        list();
        String generation = values.get(GENERATION);
        available = false;
        cache.invalidateAfterCommit();
        assertThat(list().items()).hasSize(1);
        available = true;
        list();
        list();
        assertThat(values.get(GENERATION)).isNotEqualTo(generation);
        verify(resources, times(3)).search(anyList(), any(), any(), any(), anyInt(), anyInt(), any());
    }
}
