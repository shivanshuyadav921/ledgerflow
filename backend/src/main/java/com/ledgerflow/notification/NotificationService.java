package com.ledgerflow.notification;

import com.ledgerflow.events.OutboxPublisher;
import com.ledgerflow.events.ProcessedEventService;
import com.ledgerflow.notification.internal.NotificationEntity;
import com.ledgerflow.notification.internal.NotificationRepository;
import com.ledgerflow.shared.UuidGenerator;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
public class NotificationService {

    private static final String CONSUMER_NAME = "notification-logger";

    private final NotificationRepository repository;
    private final ProcessedEventService processedEventService;
    private final ObjectMapper objectMapper;
    private final boolean enabled;

    public NotificationService(NotificationRepository repository,
                               ProcessedEventService processedEventService,
                               ObjectMapper objectMapper,
                               @Value("${ledgerflow.runtime:api}") String runtime,
                               @Value("${ledgerflow.workers:}") String workers) {
        this.repository = repository;
        this.processedEventService = processedEventService;
        this.objectMapper = objectMapper;
        this.enabled = "worker".equalsIgnoreCase(runtime) && workers.contains("consumer");
    }

    @KafkaListener(topics = OutboxPublisher.TOPIC_EVENTS, groupId = "ledgerflow-notification-consumers")
    @Transactional
    public void onEvent(ConsumerRecord<String, String> record) {
        if (!enabled) return;
        Header idHeader = record.headers().lastHeader("event_id");
        Header typeHeader = record.headers().lastHeader("event_type");
        if (idHeader == null || typeHeader == null) return;

        UUID eventId = UUID.fromString(new String(idHeader.value(), StandardCharsets.UTF_8));
        String eventType = new String(typeHeader.value(), StandardCharsets.UTF_8);
        if (!processedEventService.tryClaim(CONSUMER_NAME, eventId)) {
            return;
        }
        try {
            Map<String, Object> payload = objectMapper.readValue(record.value(), new TypeReference<>() {});
            UUID merchantId = payload.get("merchant_id") != null
                    ? UUID.fromString(payload.get("merchant_id").toString()) : null;
            repository.save(new NotificationEntity(
                    UuidGenerator.nextV7(),
                    merchantId,
                    eventId,
                    eventType,
                    eventType,
                    "Event " + eventType + " recorded",
                    Instant.now()
            ));
        } catch (Exception ignored) {
            // Non-critical notification formatting fallback
        }
    }
}
