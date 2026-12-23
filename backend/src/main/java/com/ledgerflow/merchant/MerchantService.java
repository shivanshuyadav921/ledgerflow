package com.ledgerflow.merchant;

import com.ledgerflow.merchant.internal.MerchantEntity;
import com.ledgerflow.merchant.internal.MerchantRepository;
import com.ledgerflow.shared.ErrorCode;
import com.ledgerflow.shared.LedgerflowException;
import com.ledgerflow.shared.UuidGenerator;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class MerchantService {

    private final MerchantRepository repository;

    public MerchantService(MerchantRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public MerchantDto createMerchant(String name, int feeBps) {
        if (name == null || name.isBlank()) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR, "Merchant name is required", false);
        }
        if (feeBps < 0 || feeBps > 10_000) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR, "fee_bps must be between 0 and 10000", false);
        }
        MerchantEntity entity = new MerchantEntity(
                UuidGenerator.nextV7(),
                name.trim(),
                feeBps,
                "INR",
                "ACTIVE",
                Instant.now()
        );
        return toDto(repository.save(entity));
    }

    @Transactional(readOnly = true)
    public MerchantDto getById(UUID id) {
        return repository.findById(id)
                .map(this::toDto)
                .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "Merchant not found", false));
    }

    @Transactional
    public MerchantDto updateName(UUID id, String name) {
        if (name == null || name.isBlank()) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR, "Merchant name is required", false);
        }
        MerchantEntity entity = repository.findById(id)
                .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "Merchant not found", false));
        entity.setName(name.trim());
        return toDto(repository.save(entity));
    }

    @Transactional
    public MerchantDto updateAdmin(UUID id, String name, Integer feeBps, String status) {
        MerchantEntity entity = repository.findById(id)
                .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "Merchant not found", false));
        if (name != null && !name.isBlank()) {
            entity.setName(name.trim());
        }
        if (feeBps != null) {
            if (feeBps < 0 || feeBps > 10_000) {
                throw new LedgerflowException(ErrorCode.VALIDATION_ERROR, "fee_bps must be between 0 and 10000", false);
            }
            entity.setFeeBps(feeBps);
        }
        if (status != null && !status.isBlank()) {
            if (!"ACTIVE".equals(status) && !"SUSPENDED".equals(status)) {
                throw new LedgerflowException(ErrorCode.VALIDATION_ERROR, "Invalid merchant status", false);
            }
            entity.setStatus(status);
        }
        return toDto(repository.save(entity));
    }

    @Transactional(readOnly = true)
    public Page<MerchantDto> listAll(Pageable pageable) {
        return repository.findAll(pageable).map(this::toDto);
    }

    private MerchantDto toDto(MerchantEntity e) {
        return new MerchantDto(e.getId(), e.getName(), e.getFeeBps(), e.getCurrency(), e.getStatus(), e.getCreatedAt());
    }
}
