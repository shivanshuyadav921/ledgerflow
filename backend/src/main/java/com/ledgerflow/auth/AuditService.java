package com.ledgerflow.auth;

import com.ledgerflow.auth.internal.AuditLogEntity;
import com.ledgerflow.auth.internal.AuditLogRepository;
import com.ledgerflow.shared.UuidGenerator;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
public class AuditService {

    private final AuditLogRepository repository;
    private final ObjectMapper objectMapper;

    public AuditService(AuditLogRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void record(UUID actorUserId, UUID actorApiKeyId, String role, String action,
                       String resourceType, UUID resourceId, UUID merchantId,
                       String ip, String userAgent, Map<String, Object> details) {
        String payloadJson = "{}";
        if (details != null && !details.isEmpty()) {
            try {
                payloadJson = objectMapper.writeValueAsString(details);
            } catch (Exception e) {
                payloadJson = "{}";
            }
        }
        repository.save(new AuditLogEntity(
                UuidGenerator.nextV7(),
                actorUserId,
                actorApiKeyId,
                role != null ? role : "ANONYMOUS",
                action,
                resourceType,
                resourceId,
                merchantId,
                ip,
                userAgent,
                payloadJson,
                Instant.now()
        ));
    }

    @Transactional(readOnly = true)
    public Page<AuditLogDto> listForMerchant(UUID merchantId, Pageable pageable) {
        return repository.findByMerchantIdOrderByCreatedAtDesc(merchantId, pageable).map(this::toDto);
    }

    @Transactional(readOnly = true)
    public Page<AuditLogDto> listAll(Pageable pageable) {
        return repository.findAllByOrderByCreatedAtDesc(pageable).map(this::toDto);
    }

    private AuditLogDto toDto(AuditLogEntity e) {
        return new AuditLogDto(
                e.getId(), e.getActorUserId(), e.getActorApiKeyId(),
                e.getRole(), e.getAction(), e.getResourceType(),
                e.getResourceId(), e.getMerchantId(), e.getIp(), e.getCreatedAt()
        );
    }
}
