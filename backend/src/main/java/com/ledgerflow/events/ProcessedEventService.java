package com.ledgerflow.events;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class ProcessedEventService {

    private final JdbcTemplate jdbcTemplate;

    public ProcessedEventService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Atomically claims (consumerName, eventId) inside the caller's transaction.
     * Returns true if this consumer has not processed this event yet.
     */
    @Transactional
    public boolean tryClaim(String consumerName, UUID eventId) {
        int inserted = jdbcTemplate.update(
                "INSERT INTO processed_events (consumer_name, event_id, processed_at) VALUES (?, ?, now()) ON CONFLICT DO NOTHING",
                consumerName, eventId
        );
        return inserted == 1;
    }
}
