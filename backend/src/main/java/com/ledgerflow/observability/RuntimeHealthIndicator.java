package com.ledgerflow.observability;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

@Component("ledgerflowRuntime")
public class RuntimeHealthIndicator implements HealthIndicator {

    private final String runtime;
    private final String workers;

    public RuntimeHealthIndicator(@Value("${ledgerflow.runtime:api}") String runtime,
                                  @Value("${ledgerflow.workers:}") String workers) {
        this.runtime = runtime;
        this.workers = workers;
    }

    @Override
    public Health health() {
        return Health.up()
                .withDetail("runtime", runtime)
                .withDetail("workers", workers)
                .build();
    }
}
