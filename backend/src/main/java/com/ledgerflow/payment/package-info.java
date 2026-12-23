@org.springframework.modulith.ApplicationModule(
        displayName = "Payment",
        allowedDependencies = {"shared", "merchant", "customer", "order", "ledger", "events"}
)
package com.ledgerflow.payment;
