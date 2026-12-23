package com.ledgerflow.order;

import com.ledgerflow.customer.CustomerService;
import com.ledgerflow.order.internal.OrderEntity;
import com.ledgerflow.order.internal.OrderRepository;
import com.ledgerflow.shared.CurrencyCode;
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
public class OrderService {

    private final OrderRepository repository;
    private final CustomerService customerService;

    public OrderService(OrderRepository repository, CustomerService customerService) {
        this.repository = repository;
        this.customerService = customerService;
    }

    @Transactional
    public OrderDto create(UUID merchantId, UUID customerId, long amountMinor, String currency, String merchantOrderRef) {
        if (amountMinor <= 0) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR, "Order amount must be positive", false);
        }
        CurrencyCode.fromString(currency);
        if (merchantOrderRef == null || merchantOrderRef.isBlank()) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR, "merchant_order_ref is required", false);
        }
        // Enforces tenant ownership of customer (404 if cross-tenant)
        customerService.getForMerchant(customerId, merchantId);

        if (repository.existsByMerchantIdAndMerchantOrderRef(merchantId, merchantOrderRef.trim())) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR, "Duplicate merchant_order_ref", false);
        }
        OrderEntity saved = repository.save(new OrderEntity(
                UuidGenerator.nextV7(),
                merchantId,
                customerId,
                amountMinor,
                "INR",
                "OPEN",
                merchantOrderRef.trim(),
                Instant.now()
        ));
        return toDto(saved);
    }

    @Transactional(readOnly = true)
    public OrderDto getForMerchant(UUID id, UUID merchantId) {
        return repository.findByIdAndMerchantId(id, merchantId)
                .map(this::toDto)
                .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "Order not found", false));
    }

    @Transactional(readOnly = true)
    public OrderDto getById(UUID id) {
        return repository.findById(id)
                .map(this::toDto)
                .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "Order not found", false));
    }

    @Transactional(readOnly = true)
    public Page<OrderDto> listForMerchant(UUID merchantId, Pageable pageable) {
        return repository.findByMerchantId(merchantId, pageable).map(this::toDto);
    }

    @Transactional(readOnly = true)
    public Page<OrderDto> listAll(Pageable pageable) {
        return repository.findAll(pageable).map(this::toDto);
    }

    @Transactional
    public void markPaid(UUID orderId) {
        OrderEntity entity = repository.findById(orderId)
                .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "Order not found", false));
        entity.setStatus("PAID");
        repository.save(entity);
    }

    @Transactional
    public void markCancelled(UUID orderId) {
        OrderEntity entity = repository.findById(orderId)
                .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "Order not found", false));
        entity.setStatus("CANCELLED");
        repository.save(entity);
    }

    private OrderDto toDto(OrderEntity e) {
        return new OrderDto(
                e.getId(), e.getMerchantId(), e.getCustomerId(),
                e.getAmountMinor(), e.getCurrency(), e.getStatus(),
                e.getMerchantOrderRef(), e.getCreatedAt()
        );
    }
}
