package com.ledgerflow.admin;

import com.ledgerflow.shared.ErrorCode;
import com.ledgerflow.shared.LedgerflowException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class FailureInjectionService {

    private final boolean enabled;
    private final Map<String, Boolean> activeScenarios = new ConcurrentHashMap<>();

    public FailureInjectionService(@Value("${ledgerflow.failures.enabled:false}") boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setScenario(String scenario, boolean active) {
        if (!enabled) {
            throw new LedgerflowException(ErrorCode.FORBIDDEN,
                    "Failure injection is disabled outside dev/demo profiles", false);
        }
        activeScenarios.put(scenario, active);
    }

    public boolean isScenarioActive(String scenario) {
        return enabled && Boolean.TRUE.equals(activeScenarios.get(scenario));
    }

    public Map<String, Boolean> listScenarios() {
        return Collections.unmodifiableMap(activeScenarios);
    }
}
