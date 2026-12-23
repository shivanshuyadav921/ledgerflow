@org.springframework.modulith.ApplicationModule(
        displayName = "Refund",
        allowedDependencies = {"shared", "payment", "ledger", "events"}
)
package com.ledgerflow.refund;
