package com.ledgerflow;

import com.ledgerflow.auth.AuthService;
import com.ledgerflow.auth.Role;
import com.ledgerflow.customer.CustomerDto;
import com.ledgerflow.customer.CustomerService;
import com.ledgerflow.ledger.*;
import com.ledgerflow.ledger.LedgerAccountDto.EntryLine;
import com.ledgerflow.order.OrderDto;
import com.ledgerflow.order.OrderService;
import com.ledgerflow.payment.PaymentDto;
import com.ledgerflow.payment.PaymentService;
import com.ledgerflow.payment.PaymentService.CreatePaymentCommand;
import com.ledgerflow.refund.RefundService;
import com.ledgerflow.refund.SettlementService;
import com.ledgerflow.shared.CurrencyCode;
import com.ledgerflow.shared.UuidGenerator;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("integration")
@Testcontainers
@SpringBootTest
@ActiveProfiles("idempotency-storm")
class LedgerflowIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.7")
            .withDatabaseName("ledgerflow")
            .withUsername("ledgerflow_migrate")
            .withPassword("ledgerflow_migrate_pw");

    @Container
    static KafkaContainer kafka = new KafkaContainer("apache/kafka:4.4.0");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.flyway.url", postgres::getJdbcUrl);
        registry.add("spring.flyway.user", postgres::getUsername);
        registry.add("spring.flyway.password", postgres::getPassword);
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
    }

    @Autowired AuthService authService;
    @Autowired CustomerService customerService;
    @Autowired OrderService orderService;
    @Autowired PaymentService paymentService;
    @Autowired RefundService refundService;
    @Autowired SettlementService settlementService;
    @Autowired LedgerPostingService ledgerPostingService;
    @Autowired LedgerReconciliationService reconciliationService;
    @Autowired JdbcTemplate jdbcTemplate;

    @Test
    void databaseRejectsUnbalancedUpdateDeleteAndDuplicateJournals() {
        UUID paymentClearing = ledgerPostingService.getPlatformAccountId(AccountCode.PAYMENT_CLEARING, CurrencyCode.INR);
        UUID feeRevenue = ledgerPostingService.getPlatformAccountId(AccountCode.FEE_REVENUE, CurrencyCode.INR);
        UUID sourceId = UuidGenerator.nextV7();

        // Unbalanced journal rejected by deferred constraint trigger
        assertThatThrownBy(() -> jdbcTemplate.execute("""
                INSERT INTO ledger_journals (id, journal_type, source_type, source_id, currency, posted_at)
                VALUES ('%s', 'FEE', 'PAYMENT', '%s', 'INR', now());
                INSERT INTO ledger_entries (id, journal_id, account_id, debit_minor, credit_minor, currency, posted_at)
                VALUES ('%s', '%s', '%s', 100, 0, 'INR', now()),
                       ('%s', '%s', '%s', 0, 50, 'INR', now());
                """.formatted(
                UuidGenerator.nextV7(), sourceId,
                UuidGenerator.nextV7(), UuidGenerator.nextV7(), paymentClearing,
                UuidGenerator.nextV7(), UuidGenerator.nextV7(), feeRevenue)))
                .isInstanceOf(DataAccessException.class);

        // Valid posting succeeds
        var journal = ledgerPostingService.postJournal(
                JournalType.FEE, SourceType.PAYMENT, sourceId, CurrencyCode.INR,
                List.of(EntryLine.debit(paymentClearing, 500), EntryLine.credit(feeRevenue, 500)));

        // Duplicate (source_type, source_id, journal_type) rejected
        assertThatThrownBy(() -> ledgerPostingService.postJournal(
                JournalType.FEE, SourceType.PAYMENT, sourceId, CurrencyCode.INR,
                List.of(EntryLine.debit(paymentClearing, 500), EntryLine.credit(feeRevenue, 500))))
                .isInstanceOf(DataAccessException.class);

        // UPDATE and DELETE on ledger_journals / ledger_entries rejected by trigger
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE ledger_journals SET currency = 'USD' WHERE id = ?", journal.id()))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbcTemplate.update(
                "DELETE FROM ledger_entries WHERE journal_id = ?", journal.id()))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void hundredConcurrentIdenticalPaymentsCreateExactlyOnePaymentAndCapture() throws Exception {
        var user = authService.registerMerchant("storm-" + UUID.randomUUID() + "@test.dev", "Password123!", "Storm Co");
        CustomerDto customer = customerService.create(user.merchantId(), "cust@storm.dev", "Storm Customer");
        OrderDto order = orderService.create(user.merchantId(), customer.id(), 10_000L, "INR", "ORD-STORM-1");
        String idemKey = "storm-key-" + UUID.randomUUID();

        ExecutorService pool = Executors.newFixedThreadPool(32);
        CountDownLatch startGate = new CountDownLatch(1);
        List<Future<PaymentService.CreatePaymentOutcome>> futures = new ArrayList<>();

        for (int i = 0; i < 100; i++) {
            futures.add(pool.submit(() -> {
                startGate.await();
                return paymentService.createPayment(
                        user.merchantId(),
                        new CreatePaymentCommand(order.id(), customer.id(), 10_000L, "INR", "automatic"),
                        idemKey,
                        "/api/v1/payments",
                        UUID.randomUUID(),
                        "API_KEY",
                        "success"
                );
            }));
        }
        startGate.countDown();

        int successCount = 0;
        for (Future<PaymentService.CreatePaymentOutcome> f : futures) {
            var outcome = f.get(30, TimeUnit.SECONDS);
            assertThat(outcome.httpStatus()).isIn(200, 201);
            successCount++;
        }
        pool.shutdown();

        assertThat(successCount).isEqualTo(100);
        Integer paymentRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payments WHERE order_id = ?", Integer.class, order.id());
        assertThat(paymentRows).isEqualTo(1);

        var recon = reconciliationService.reconcile();
        assertThat(recon.mismatches()).isEmpty();
    }

    @Test
    void fullRefundAfterFeeLeavesNegativeMerchantPayable() {
        var user = authService.registerMerchant("neg-" + UUID.randomUUID() + "@test.dev", "Password123!", "Neg Co");
        CustomerDto customer = customerService.create(user.merchantId(), "cust@neg.dev", "Neg Customer");
        OrderDto order = orderService.create(user.merchantId(), customer.id(), 10_000L, "INR", "ORD-NEG-1");

        var pay = paymentService.createPayment(
                user.merchantId(),
                new CreatePaymentCommand(order.id(), customer.id(), 10_000L, "INR", "automatic"),
                "pay-" + UUID.randomUUID(), "/api/v1/payments", UUID.randomUUID(), "USER", "success");

        refundService.createRefund(
                user.merchantId(), pay.payment().id(), 10_000L, "INR",
                "ref-" + UUID.randomUUID(), "/api/v1/payments/" + pay.payment().id() + "/refunds",
                "USER", "success");

        var accounts = ledgerPostingService.listAccountsForMerchant(user.merchantId());
        assertThat(accounts).hasSize(1);
        // 10000 captured - 200 fee (200 bps) - 10000 refunded = -200
        assertThat(accounts.get(0).balanceMinor()).isEqualTo(-200L);
        assertThat(reconciliationService.reconcile().mismatches()).isEmpty();
    }
}
