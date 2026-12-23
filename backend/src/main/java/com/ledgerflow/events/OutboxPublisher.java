package com.ledgerflow.events;

import com.ledgerflow.events.internal.OutboxEventEntity;
import com.ledgerflow.events.internal.OutboxEventRepository;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Component
public class OutboxPublisher {

    public static final String TOPIC_EVENTS = "ledgerflow.events";
    public static final String TOPIC_DLQ = "ledgerflow.events.dlq";
    private static final int MAX_ATTEMPTS = 10;
    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

    private final OutboxEventRepository repository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final boolean enabled;

    public OutboxPublisher(OutboxEventRepository repository,
                           KafkaTemplate<String, String> kafkaTemplate,
                           @Value("${ledgerflow.runtime:api}") String runtime,
                           @Value("${ledgerflow.workers:}") String workers) {
        this.repository = repository;
        this.kafkaTemplate = kafkaTemplate;
        this.enabled = "worker".equalsIgnoreCase(runtime) && workers.contains("outbox");
    }

    @Scheduled(fixedDelay = 500)
    @Transactional
    public void pollAndPublish() {
        if (!enabled) {
            return;
        }
        publishBatch(50);
    }

    @Transactional
    public int publishBatch(int batchSize) {
        List<OutboxEventEntity> batch = repository.lockNextPendingBatch(batchSize);
        int published = 0;
        for (OutboxEventEntity event : batch) {
            try {
                ProducerRecord<String, String> record = new ProducerRecord<>(
                        TOPIC_EVENTS,
                        event.getPaymentId().toString(),
                        event.getPayload()
                );
                record.headers().add(new RecordHeader("event_id", event.getEventId().toString().getBytes(StandardCharsets.UTF_8)));
                record.headers().add(new RecordHeader("sequence", Long.toString(event.getSequence()).getBytes(StandardCharsets.UTF_8)));
                record.headers().add(new RecordHeader("schema_version", Integer.toString(event.getSchemaVersion()).getBytes(StandardCharsets.UTF_8)));
                record.headers().add(new RecordHeader("correlation_id", event.getCorrelationId().toString().getBytes(StandardCharsets.UTF_8)));
                record.headers().add(new RecordHeader("event_type", event.getEventType().getBytes(StandardCharsets.UTF_8)));

                kafkaTemplate.send(record).get(5, TimeUnit.SECONDS);
                event.setPublishStatus("PUBLISHED");
                event.setPublishedAt(Instant.now());
                published++;
            } catch (Exception ex) {
                int attempts = event.getAttemptCount() + 1;
                event.setAttemptCount(attempts);
                log.warn("Outbox publish failed for event {} (attempt {}): {}",
                        event.getEventId(), attempts, ex.getMessage());
                if (attempts >= MAX_ATTEMPTS) {
                    event.setPublishStatus("FAILED");
                }
            }
            repository.save(event);
        }
        return published;
    }

    @Configuration
    static class KafkaTopicsConfig {
        @Bean
        NewTopic eventsTopic() {
            return TopicBuilder.name(TOPIC_EVENTS).partitions(6).replicas(1).build();
        }

        @Bean
        NewTopic dlqTopic() {
            return TopicBuilder.name(TOPIC_DLQ).partitions(3).replicas(1).build();
        }
    }
}
