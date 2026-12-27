package com.financeflow.service;

import com.financeflow.entity.OutboxEvent;
import com.financeflow.repository.OutboxEventRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Manages durable Transactional Outbox events with bounded retry semantics.
 */
@Service
public class OutboxService {

    public static final int DEFAULT_MAX_RETRIES = 5;

    private final OutboxEventRepository repository;

    public OutboxService(OutboxEventRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public OutboxEvent enqueue(String aggregateType, String aggregateId, String eventType, String payload) {
        if (aggregateType == null || aggregateType.isBlank()) {
            throw new IllegalArgumentException("aggregateType must not be blank");
        }
        if (aggregateId == null || aggregateId.isBlank()) {
            throw new IllegalArgumentException("aggregateId must not be blank");
        }
        if (eventType == null || eventType.isBlank()) {
            throw new IllegalArgumentException("eventType must not be blank");
        }
        if (payload == null || payload.isBlank()) {
            throw new IllegalArgumentException("payload must not be blank");
        }
        OutboxEvent event = new OutboxEvent(aggregateType, aggregateId, eventType, payload);
        return repository.save(event);
    }

    @Transactional(readOnly = true)
    public List<OutboxEvent> fetchPending(int batchSize) {
        int safeBatch = Math.max(1, Math.min(batchSize, 500));
        return repository.findByStatusOrderByCreatedAtAsc(
                OutboxEvent.Status.PENDING,
                PageRequest.of(0, safeBatch)
        );
    }

    @Transactional
    public OutboxEvent markPublished(OutboxEvent event) {
        event.markPublished(Instant.now());
        return repository.save(event);
    }

    @Transactional
    public OutboxEvent markFailed(OutboxEvent event, String error) {
        event.recordFailure(error, DEFAULT_MAX_RETRIES);
        return repository.save(event);
    }
}
