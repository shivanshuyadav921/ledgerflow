@org.springframework.modulith.ApplicationModule(
        displayName = "API",
        allowedDependencies = {
                "shared", "auth", "merchant", "customer", "order",
                "ledger", "payment", "refund", "events", "webhook",
                "notification", "admin", "observability"
        }
)
package com.ledgerflow.api;
