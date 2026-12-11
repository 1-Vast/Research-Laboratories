package com.labflow.research.application;

import com.labflow.research.infrastructure.ArtifactStorage;
import com.labflow.research.infrastructure.persistence.ArtifactStore;
import com.labflow.shared.error.BusinessException;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;

@Component
@EnableScheduling
public class ArtifactCleanup {
    private final ArtifactStore store;
    private final ArtifactStorage storage;
    private final Clock clock;
    private final TransactionTemplate transactions;

    public ArtifactCleanup(ArtifactStore store, ArtifactStorage storage, Clock clock,
                           PlatformTransactionManager transactionManager) {
        this.store = store;
        this.storage = storage;
        this.clock = clock;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 60_000)
    public void clean() {
        Instant expiredAt = clock.instant().minus(ArtifactService.UPLOAD_TTL);
        for (Long id : store.expiredUploads(expiredAt)) {
            transactions.executeWithoutResult(transaction ->
                    store.findAttachment(id, true)
                            .filter(attachment -> !attachment.ready() && !attachment.createdAt().isAfter(expiredAt))
                            .ifPresent(store::detach));
        }
        for (String key : store.deletionQueue()) {
            try {
                storage.remove(key);
                store.finishDeletion(key);
            } catch (BusinessException unavailable) {
                // The queue survives restarts and is retried after storage recovers.
                break;
            }
        }
    }
}
