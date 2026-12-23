package com.ledgerflow.auth.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Immutable
@Table(name = "audit_logs")
public class AuditLogEntity {

    @Id
    private UUID id;

    @Column(name = "actor_user_id")
    private UUID actorUserId;

    @Column(name = "actor_api_key_id")
    private UUID actorApiKeyId;

    @Column(nullable = false)
    private String role;

    @Column(nullable = false)
    private String action;

    @Column(name = "resource_type", nullable = false)
    private String resourceType;

    @Column(name = "resource_id")
    private UUID resourceId;

    @Column(name = "merchant_id")
    private UUID merchantId;

    private String ip;

    @Column(name = "user_agent")
    private String userAgent;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private String payload;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AuditLogEntity() {
    }

    public AuditLogEntity(UUID id, UUID actorUserId, UUID actorApiKeyId, String role,
                          String action, String resourceType, UUID resourceId,
                          UUID merchantId, String ip, String userAgent, String payload, Instant createdAt) {
        this.id = id;
        this.actorUserId = actorUserId;
        this.actorApiKeyId = actorApiKeyId;
        this.role = role;
        this.action = action;
        this.resourceType = resourceType;
        this.resourceId = resourceId;
        this.merchantId = merchantId;
        this.ip = ip;
        this.userAgent = userAgent;
        this.payload = payload;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getActorUserId() { return actorUserId; }
    public UUID getActorApiKeyId() { return actorApiKeyId; }
    public String getRole() { return role; }
    public String getAction() { return action; }
    public String getResourceType() { return resourceType; }
    public UUID getResourceId() { return resourceId; }
    public UUID getMerchantId() { return merchantId; }
    public String getIp() { return ip; }
    public String getUserAgent() { return userAgent; }
    public String getPayload() { return payload; }
    public Instant getCreatedAt() { return createdAt; }
}
