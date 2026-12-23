package com.ledgerflow.webhook;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class WebhookDeliveryWorker {

    private final WebhookService webhookService;
    private final boolean enabled;

    public WebhookDeliveryWorker(WebhookService webhookService,
                                 @Value("${ledgerflow.runtime:api}") String runtime,
                                 @Value("${ledgerflow.workers:}") String workers) {
        this.webhookService = webhookService;
        this.enabled = "worker".equalsIgnoreCase(runtime) && workers.contains("webhook");
    }

    @Scheduled(fixedDelay = 1000)
    public void pollAndDeliver() {
        if (!enabled) {
            return;
        }
        webhookService.deliverDueBatch();
    }
}
