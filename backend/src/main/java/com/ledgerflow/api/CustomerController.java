package com.ledgerflow.api;

import com.ledgerflow.auth.AuditService;
import com.ledgerflow.auth.AuthPrincipal;
import com.ledgerflow.auth.Role;
import com.ledgerflow.auth.SecurityUtils;
import com.ledgerflow.customer.CustomerDto;
import com.ledgerflow.customer.CustomerService;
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
@RequestMapping("/api/v1/customers")
public class CustomerController {

    public record CreateCustomerRequest(String email, String name) {}
    public record UpdateCustomerRequest(String name) {}

    private final CustomerService customerService;
    private final AuditService auditService;

    public CustomerController(CustomerService customerService, AuditService auditService) {
        this.customerService = customerService;
        this.auditService = auditService;
    }

    @PostMapping
    public ResponseEntity<CustomerDto> create(@RequestBody CreateCustomerRequest req) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        if (p.role() != Role.MERCHANT || p.merchantId() == null) {
            throw new LedgerflowException(ErrorCode.FORBIDDEN, "Merchant role required", false);
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(customerService.create(p.merchantId(), req.email(), req.name()));
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> list(
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        if (p.role() != Role.MERCHANT || p.merchantId() == null) {
            throw new LedgerflowException(ErrorCode.FORBIDDEN, "Merchant role required", false);
        }
        Page<CustomerDto> res = customerService.listForMerchant(
                p.merchantId(), q, PageRequest.of(page, Math.min(size, 100)));
        return ResponseEntity.ok(Map.of(
                "items", res.getContent(),
                "page", res.getNumber(),
                "size", res.getSize(),
                "total", res.getTotalElements()
        ));
    }

    @GetMapping("/{id}")
    public ResponseEntity<CustomerDto> getOne(@PathVariable UUID id) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        return switch (p.role()) {
            case MERCHANT -> ResponseEntity.ok(customerService.getForMerchant(id, p.merchantId()));
            case CUSTOMER -> {
                if (!id.equals(p.customerId())) {
                    throw new LedgerflowException(ErrorCode.NOT_FOUND, "Customer not found", false);
                }
                yield ResponseEntity.ok(customerService.getById(id));
            }
            case ADMIN -> ResponseEntity.ok(customerService.getById(id));
            case SUPPORT -> {
                CustomerDto dto = customerService.getById(id);
                auditService.record(p.userId(), null, Role.SUPPORT.name(), "SUPPORT_READ",
                        "CUSTOMER", id, dto.merchantId(), null, null, Map.of());
                yield ResponseEntity.ok(dto);
            }
        };
    }

    @PatchMapping("/{id}")
    public ResponseEntity<CustomerDto> update(@PathVariable UUID id, @RequestBody UpdateCustomerRequest req) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        if (p.role() != Role.MERCHANT || p.merchantId() == null) {
            throw new LedgerflowException(ErrorCode.FORBIDDEN, "Merchant role required", false);
        }
        return ResponseEntity.ok(customerService.updateForMerchant(id, p.merchantId(), req.name()));
    }
}
