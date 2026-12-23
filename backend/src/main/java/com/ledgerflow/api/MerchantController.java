package com.ledgerflow.api;

import com.ledgerflow.auth.AuthPrincipal;
import com.ledgerflow.auth.Role;
import com.ledgerflow.auth.SecurityUtils;
import com.ledgerflow.merchant.MerchantDto;
import com.ledgerflow.merchant.MerchantService;
import com.ledgerflow.shared.ErrorCode;
import com.ledgerflow.shared.LedgerflowException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/merchants")
public class MerchantController {

    public record PatchMerchantRequest(String name) {}

    private final MerchantService merchantService;

    public MerchantController(MerchantService merchantService) {
        this.merchantService = merchantService;
    }

    @GetMapping("/me")
    public ResponseEntity<MerchantDto> getMe() {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        if (p.role() != Role.MERCHANT || p.merchantId() == null) {
            throw new LedgerflowException(ErrorCode.FORBIDDEN, "Merchant role required", false);
        }
        return ResponseEntity.ok(merchantService.getById(p.merchantId()));
    }

    @PatchMapping("/me")
    public ResponseEntity<MerchantDto> patchMe(@RequestBody PatchMerchantRequest req) {
        AuthPrincipal p = SecurityUtils.currentPrincipal();
        if (p.role() != Role.MERCHANT || p.merchantId() == null) {
            throw new LedgerflowException(ErrorCode.FORBIDDEN, "Merchant role required", false);
        }
        return ResponseEntity.ok(merchantService.updateName(p.merchantId(), req.name()));
    }
}
