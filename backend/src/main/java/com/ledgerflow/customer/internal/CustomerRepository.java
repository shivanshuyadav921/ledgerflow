package com.ledgerflow.customer.internal;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface CustomerRepository extends JpaRepository<CustomerEntity, UUID> {

    Optional<CustomerEntity> findByIdAndMerchantId(UUID id, UUID merchantId);

    boolean existsByMerchantIdAndEmailIgnoreCase(UUID merchantId, String email);

    @Query("""
            SELECT c FROM CustomerEntity c
            WHERE c.merchantId = :merchantId
              AND (:q IS NULL OR LOWER(c.email) LIKE LOWER(CONCAT('%', :q, '%'))
                   OR LOWER(c.name) LIKE LOWER(CONCAT('%', :q, '%')))
            """)
    Page<CustomerEntity> searchByMerchant(@Param("merchantId") UUID merchantId,
                                          @Param("q") String q,
                                          Pageable pageable);
}
