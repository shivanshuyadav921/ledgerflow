package com.ledgerflow.api.seed;

import com.ledgerflow.auth.AuthService;
import com.ledgerflow.auth.Role;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile({"dev", "demo"})
public class DemoDataSeeder implements ApplicationRunner {

    private final AuthService authService;

    public DemoDataSeeder(AuthService authService) {
        this.authService = authService;
    }

    @Override
    public void run(ApplicationArguments args) {
        authService.createProvisionedUser("admin@ledgerflow.dev", "AdminPass123!", Role.ADMIN, null, null);
        authService.createProvisionedUser("support@ledgerflow.dev", "SupportPass123!", Role.SUPPORT, null, null);
        try {
            authService.registerMerchant("merchant@ledgerflow.dev", "MerchantPass123!", "Acme Demo Store");
        } catch (Exception ignored) {
            // Already seeded
        }
    }
}
