package com.financeflow.service;

import com.financeflow.entity.OutboxEvent;
import com.financeflow.repository.OutboxEventRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest
@Import(OutboxService.class)
class OutboxServiceTest {

    @Autowired
    private OutboxService outboxService;

    @Autowired
    private OutboxEventRepository repository;

    @Test
    void enqueueAndPublishLifecycle() {
        OutboxEvent saved = outboxService.enqueue(
                "MeshSettlement",
                "pkt-101",
                "MESH_PACKET_SETTLED",
                "{\"amount\":150.00}"
        );

        assertNotNull(saved.getId());
        assertEquals(OutboxEvent.Status.PENDING, saved.getStatus());
        assertEquals(0, saved.getRetryCount());

        List<OutboxEvent> pending = outboxService.fetchPending(10);
        assertEquals(1, pending.size());
        assertEquals(saved.getId(), pending.get(0).getId());

        OutboxEvent published = outboxService.markPublished(saved);
        assertEquals(OutboxEvent.Status.PUBLISHED, published.getStatus());
        assertNotNull(published.getPublishedAt());
        assertNull(published.getLastError());
        assertTrue(outboxService.fetchPending(10).isEmpty());
    }

    @Test
    void markFailedTransitionsToFailedAfterMaxRetries() {
        OutboxEvent event = outboxService.enqueue(
                "Transaction",
                "tx-42",
                "TX_CREATED",
                "{\"amount\":25.00}"
        );

        for (int i = 1; i < OutboxService.DEFAULT_MAX_RETRIES; i++) {
            outboxService.markFailed(event, "temporary broker error " + i);
            assertEquals(OutboxEvent.Status.PENDING, event.getStatus());
            assertEquals(i, event.getRetryCount());
        }

        outboxService.markFailed(event, "permanent broker error");
        assertEquals(OutboxEvent.Status.FAILED, event.getStatus());
        assertEquals(OutboxService.DEFAULT_MAX_RETRIES, event.getRetryCount());
        assertEquals(1L, repository.countByStatus(OutboxEvent.Status.FAILED));
    }

    @Test
    void enqueueRejectsBlankInputs() {
        assertThrows(IllegalArgumentException.class,
                () -> outboxService.enqueue("", "id", "EVT", "{}"));
        assertThrows(IllegalArgumentException.class,
                () -> outboxService.enqueue("Agg", " ", "EVT", "{}"));
        assertThrows(IllegalArgumentException.class,
                () -> outboxService.enqueue("Agg", "id", "", "{}"));
        assertThrows(IllegalArgumentException.class,
                () -> outboxService.enqueue("Agg", "id", "EVT", ""));
    }
}
