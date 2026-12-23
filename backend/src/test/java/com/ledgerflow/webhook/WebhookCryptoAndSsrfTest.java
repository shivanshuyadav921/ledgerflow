package com.ledgerflow.webhook;

import com.ledgerflow.shared.LedgerflowException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WebhookCryptoAndSsrfTest {

    private final WebhookCryptoService cryptoService = new WebhookCryptoService(
            Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes()));

    @Test
    void encryptDecryptAndHmacVerification() {
        String secret = cryptoService.generateSecret();
        byte[] encrypted = cryptoService.encrypt(secret);
        assertThat(cryptoService.decrypt(encrypted)).isEqualTo(secret);

        Instant now = Instant.now();
        String body = "{\"event\":\"PaymentCaptured\"}";
        String sig = cryptoService.signHeader(secret, now.getEpochSecond(), body);

        assertThat(cryptoService.verifySignature(secret, sig, body, now)).isTrue();
        assertThat(cryptoService.verifySignature(secret, sig, body + " ", now)).isFalse();
        assertThat(cryptoService.verifySignature(secret, sig, body, now.plusSeconds(301))).isFalse();
    }

    @Test
    void ssrfGuardBlocksMetadataAndPrivateIps() {
        SsrfGuard strictGuard = new SsrfGuard(false);

        assertThatThrownBy(() -> strictGuard.validateUrl("http://example.com/hook"))
                .isInstanceOf(LedgerflowException.class);
        assertThatThrownBy(() -> strictGuard.validateUrl("https://169.254.169.254/latest/meta-data"))
                .isInstanceOf(LedgerflowException.class);
        assertThatThrownBy(() -> strictGuard.validateUrl("https://10.0.0.1/hook"))
                .isInstanceOf(LedgerflowException.class);
        assertThatThrownBy(() -> strictGuard.validateUrl("https://127.0.0.1/hook"))
                .isInstanceOf(LedgerflowException.class);

        SsrfGuard devGuard = new SsrfGuard(true);
        assertThat(devGuard.validateUrl("http://localhost:9000/webhook").getHost()).isEqualTo("localhost");
    }
}
