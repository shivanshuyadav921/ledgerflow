package com.ledgerflow.api;

import com.ledgerflow.auth.AuditService;
import com.ledgerflow.auth.AuthPrincipal;
import com.ledgerflow.auth.Role;
import com.ledgerflow.auth.SecurityUtils;
import com.ledgerflow.order.OrderDto;
import com.ledgerflow.order.OrderService;
import com.ledgerflow.shared.ErrorCode;
import com.ledgerflow.shared.LedgerflowException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {

    public record CreateOrderRequest(UUID customer_id, long amount_minor, String currency, String merchant_order_ref) {}

    private final OrderService orderService;
    private final AuditService auditService;

    public OrderController(OrderService orderService, AuditService auditService) {
        this.orderService = orderService;
        this.auditService = auditService;
    }

    @PostMapping
    public ResponseEntity<OrderDto> create(@RequestBody CreateOrderRequest req) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        if (p.role() != Role.MERCHANT || p.merchantId() == null) {
            throw new LedgerflowException(ErrorCode.FORBIDDEN, "Merchant role required", false);
        }
        OrderDto created = orderService.create(
                p.merchantId(), req.customer_id(), req.amount_minor(),
                req.currency() != null ? req.currency() : "INR", req.merchant_order_ref());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        PageRequest pageable = PageRequest.of(page, Math.min(size, 100));
        Page<OrderDto> res = switch (p.role()) {
            case MERCHANT -> orderService.listForMerchant(p.merchantId(), pageable);
            case ADMIN -> orderService.listAll(pageable);
            case SUPPORT -> {
                auditService.record(p.userId(), null, Role.SUPPORT.name(), "SUPPORT_LIST",
                        "ORDER", null, null, null, null, Map.of());
                yield orderService.listAll(pageable);
            }
            case CUSTOMER -> throw new LedgerflowException(ErrorCode.FORBIDDEN, "Forbidden", false);
        };
        return ResponseEntity.ok(Map.of(
                "items", res.getContent(),
                "page", res.getNumber(),
                "size", res.getSize(),
                "total", res.getTotalElements()
        ));
    }

    @GetMapping("/{id}")
    public ResponseEntity<OrderDto> getOne(@PathVariable UUID id) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        return switch (p.role()) {
            case MERCHANT -> ResponseEntity.ok(orderService.getForMerchant(id, p.merchantId()));
            case ADMIN -> ResponseEntity.ok(orderService.getById(id));
            case SUPPORT -> {
                OrderDto dto = orderService.getById(id);
                auditService.record(p.userId(), null, Role.SUPPORT.name(), "SUPPORT_READ",
                        "ORDER", id, dto.merchantId(), null, null, Map.of());
                yield ResponseEntity.ok(dto);
            }
            case CUSTOMER -> throw new LedgerflowException(ErrorCode.FORBIDDEN, "Forbidden", false);
        };
    }
}
