package com.ledgerflow.webhook.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "webhook_endpoints")
public class WebhookEndpointEntity {

    @Id
    private UUID id;

    @Column(name = "merchant_id", nullable = false)
    private UUID merchantId;

    @Column(nullable = false)
    private String url;

    @Column(name = "secret_ciphertext", nullable = false)
    private byte[] secretCiphertext;

    @Column(name = "secret_kid", nullable = false)
    private String secretKid;

    @Column(name = "secret_last4", nullable = false)
    private String secretLast4;

    @Column(nullable = false)
    private String status;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "event_types", nullable = false, columnDefinition = "text[]")
    private String[] eventTypes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected WebhookEndpointEntity() {
    }

    public WebhookEndpointEntity(UUID id, UUID merchantId, String url, byte[] secretCiphertext,
                                 String secretKid, String secretLast4, String status,
                                 String[] eventTypes, Instant createdAt) {
        this.id = id;
        this.merchantId = merchantId;
        this.url = url;
        this.secretCiphertext = secretCiphertext;
        this.secretKid = secretKid;
        this.secretLast4 = secretLast4;
        this.status = status;
        this.eventTypes = eventTypes;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getMerchantId() { return merchantId; }
    public String getUrl() { return url; }
    public byte[] getSecretCiphertext() { return secretCiphertext; }
    public void setSecretCiphertext(byte[] secretCiphertext) { this.secretCiphertext = secretCiphertext; }
    public String getSecretLast4() { return secretLast4; }
    public void setSecretLast4(String secretLast4) { this.secretLast4 = secretLast4; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String[] getEventTypes() { return eventTypes; }
    public Instant getCreatedAt() { return createdAt; }
}
