package com.ledgerflow.webhook;

import com.ledgerflow.events.OutboxPublisher;
import com.ledgerflow.events.ProcessedEventService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

@Component
public class WebhookKafkaConsumer {

    private static final String CONSUMER_NAME = "webhook-dispatcher";
    private static final Logger log = LoggerFactory.getLogger(WebhookKafkaConsumer.class);

    private final ProcessedEventService processedEventService;
    private final WebhookService webhookService;
    private final ObjectMapper objectMapper;
    private final boolean enabled;

    public WebhookKafkaConsumer(ProcessedEventService processedEventService,
                                WebhookService webhookService,
                                ObjectMapper objectMapper,
                                @Value("${ledgerflow.runtime:api}") String runtime,
                                @Value("${ledgerflow.workers:}") String workers) {
        this.processedEventService = processedEventService;
        this.webhookService = webhookService;
        this.objectMapper = objectMapper;
        this.enabled = "worker".equalsIgnoreCase(runtime) && workers.contains("consumer");
    }

    @KafkaListener(topics = OutboxPublisher.TOPIC_EVENTS, groupId = "ledgerflow-webhook-consumers")
    @Transactional
    public void onEvent(ConsumerRecord<String, String> record) {
        if (!enabled) {
            return;
        }
        String eventIdStr = header(record, "event_id");
        String eventType = header(record, "event_type");
        if (eventIdStr == null || eventType == null) {
            return;
        }
        UUID eventId = UUID.fromString(eventIdStr);
        if (!processedEventService.tryClaim(CONSUMER_NAME, eventId)) {
            return; // Deduplicated
        }
        try {
            Map<String, Object> payload = objectMapper.readValue(record.value(), new TypeReference<>() {});
            Object merchantIdObj = payload.get("merchant_id");
            if (merchantIdObj != null) {
                UUID merchantId = UUID.fromString(merchantIdObj.toString());
                webhookService.enqueueDeliveriesForEvent(merchantId, eventId, eventType, record.value());
            }
        } catch (Exception e) {
            log.error("Failed to dispatch webhook deliveries for event {}: {}", eventId, e.getMessage());
            throw new IllegalStateException(e);
        }
    }

    private String header(ConsumerRecord<String, String> record, String name) {
        Header h = record.headers().lastHeader(name);
        return h != null ? new String(h.value(), StandardCharsets.UTF_8) : null;
    }
}
