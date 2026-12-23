package com.ledgerflow.customer;

import com.ledgerflow.customer.internal.CustomerEntity;
import com.ledgerflow.customer.internal.CustomerRepository;
import com.ledgerflow.merchant.MerchantService;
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
public class CustomerService {

    private final CustomerRepository repository;
    private final MerchantService merchantService;

    public CustomerService(CustomerRepository repository, MerchantService merchantService) {
        this.repository = repository;
        this.merchantService = merchantService;
    }

    @Transactional
    public CustomerDto create(UUID merchantId, String email, String name) {
        merchantService.getById(merchantId);
        if (email == null || email.isBlank() || name == null || name.isBlank()) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR, "Customer email and name are required", false);
        }
        String normalizedEmail = email.trim().toLowerCase();
        if (repository.existsByMerchantIdAndEmailIgnoreCase(merchantId, normalizedEmail)) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR, "Customer email already exists for merchant", false);
        }
        CustomerEntity saved = repository.save(new CustomerEntity(
                UuidGenerator.nextV7(),
                merchantId,
                normalizedEmail,
                name.trim(),
                Instant.now()
        ));
        return toDto(saved);
    }

    @Transactional(readOnly = true)
    public Page<CustomerDto> listForMerchant(UUID merchantId, String q, Pageable pageable) {
        String filter = (q == null || q.isBlank()) ? null : q.trim();
        return repository.searchByMerchant(merchantId, filter, pageable).map(this::toDto);
    }

    @Transactional(readOnly = true)
    public CustomerDto getForMerchant(UUID id, UUID merchantId) {
        return repository.findByIdAndMerchantId(id, merchantId)
                .map(this::toDto)
                .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "Customer not found", false));
    }

    @Transactional(readOnly = true)
    public CustomerDto getById(UUID id) {
        return repository.findById(id)
                .map(this::toDto)
                .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "Customer not found", false));
    }

    @Transactional
    public CustomerDto updateForMerchant(UUID id, UUID merchantId, String name) {
        if (name == null || name.isBlank()) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR, "Customer name is required", false);
        }
        CustomerEntity entity = repository.findByIdAndMerchantId(id, merchantId)
                .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "Customer not found", false));
        entity.setName(name.trim());
        return toDto(repository.save(entity));
    }

    private CustomerDto toDto(CustomerEntity e) {
        return new CustomerDto(e.getId(), e.getMerchantId(), e.getEmail(), e.getName(), e.getCreatedAt());
    }
}
