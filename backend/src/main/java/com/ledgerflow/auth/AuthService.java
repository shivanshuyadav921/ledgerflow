package com.ledgerflow.auth;

import com.ledgerflow.auth.internal.RefreshTokenEntity;
import com.ledgerflow.auth.internal.RefreshTokenRepository;
import com.ledgerflow.auth.internal.UserEntity;
import com.ledgerflow.auth.internal.UserRepository;
import com.ledgerflow.merchant.MerchantDto;
import com.ledgerflow.merchant.MerchantService;
import com.ledgerflow.shared.ErrorCode;
import com.ledgerflow.shared.LedgerflowException;
import com.ledgerflow.shared.UuidGenerator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

@Service
public class AuthService {

    public record LoginTokens(UserDto user, String accessToken, String refreshToken) {}

    private static final SecureRandom RANDOM = new SecureRandom();
    private final Argon2PasswordEncoder passwordEncoder = Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final MerchantService merchantService;
    private final JwtService jwtService;
    private final AuditService auditService;
    private final long refreshTtlSeconds;

    public AuthService(UserRepository userRepository,
                       RefreshTokenRepository refreshTokenRepository,
                       MerchantService merchantService,
                       JwtService jwtService,
                       AuditService auditService,
                       @Value("${ledgerflow.jwt.refresh-ttl-seconds:604800}") long refreshTtlSeconds) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.merchantService = merchantService;
        this.jwtService = jwtService;
        this.auditService = auditService;
        this.refreshTtlSeconds = refreshTtlSeconds;
    }

    @Transactional
    public UserDto registerMerchant(String email, String password, String merchantName) {
        if (email == null || email.isBlank() || password == null || password.length() < 8
                || merchantName == null || merchantName.isBlank()) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR,
                    "Valid email, password (min 8 chars), and merchant_name are required", false);
        }
        String normalizedEmail = email.trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new LedgerflowException(ErrorCode.VALIDATION_ERROR, "Email already registered", false);
        }
        MerchantDto merchant = merchantService.createMerchant(merchantName.trim(), 200);
        UserEntity user = new UserEntity(
                UuidGenerator.nextV7(),
                merchant.id(),
                null,
                normalizedEmail,
                passwordEncoder.encode(password),
                Role.MERCHANT,
                "ACTIVE",
                Instant.now()
        );
        UserEntity saved = userRepository.save(user);
        auditService.record(saved.getId(), null, Role.MERCHANT.name(), "USER_REGISTERED",
                "USER", saved.getId(), merchant.id(), null, null, Map.of("email", normalizedEmail));
        return toDto(saved);
    }

    @Transactional
    public UserDto createProvisionedUser(String email, String password, Role role, UUID merchantId, UUID customerId) {
        String normalizedEmail = email.trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            return userRepository.findByEmailIgnoreCase(normalizedEmail).map(this::toDto).orElseThrow();
        }
        UserEntity user = new UserEntity(
                UuidGenerator.nextV7(),
                merchantId,
                customerId,
                normalizedEmail,
                passwordEncoder.encode(password),
                role,
                "ACTIVE",
                Instant.now()
        );
        return toDto(userRepository.save(user));
    }

    @Transactional
    public LoginTokens login(String email, String password, String ip, String userAgent) {
        if (email == null || password == null) {
            throw new LedgerflowException(ErrorCode.UNAUTHENTICATED, "Invalid credentials", false);
        }
        UserEntity user = userRepository.findByEmailIgnoreCase(email.trim())
                .orElseThrow(() -> {
                    auditService.record(null, null, "ANONYMOUS", "LOGIN_FAILED",
                            "USER", null, null, ip, userAgent, Map.of("reason", "unknown_email"));
                    return new LedgerflowException(ErrorCode.UNAUTHENTICATED, "Invalid credentials", false);
                });

        if (!"ACTIVE".equals(user.getStatus()) || !passwordEncoder.matches(password, user.getPasswordHash())) {
            auditService.record(user.getId(), null, user.getRole().name(), "LOGIN_FAILED",
                    "USER", user.getId(), user.getMerchantId(), ip, userAgent, Map.of("reason", "bad_password_or_disabled"));
            throw new LedgerflowException(ErrorCode.UNAUTHENTICATED, "Invalid credentials", false);
        }

        AuthPrincipal principal = new AuthPrincipal(
                user.getId(), null, user.getMerchantId(), user.getCustomerId(),
                user.getRole(), user.getEmail(), "COOKIE");
        String access = jwtService.issueAccessToken(principal);
        String rawRefresh = issueRefreshToken(user.getId());

        auditService.record(user.getId(), null, user.getRole().name(), "LOGIN_SUCCEEDED",
                "USER", user.getId(), user.getMerchantId(), ip, userAgent, Map.of());
        return new LoginTokens(toDto(user), access, rawRefresh);
    }

    @Transactional
    public LoginTokens refresh(String rawRefreshToken, String ip, String userAgent) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new LedgerflowException(ErrorCode.UNAUTHENTICATED, "Missing refresh token", false);
        }
        String hash = sha256Hex(rawRefreshToken);
        RefreshTokenEntity existing = refreshTokenRepository.findByTokenHash(hash)
                .orElseThrow(() -> new LedgerflowException(ErrorCode.UNAUTHENTICATED, "Invalid refresh token", false));

        if (existing.getRevokedAt() != null) {
            // Reuse of rotated/revoked token -> revoke entire family for this user
            refreshTokenRepository.revokeAllActiveForUser(existing.getUserId(), Instant.now());
            auditService.record(existing.getUserId(), null, "USER", "REFRESH_TOKEN_REUSE_DETECTED",
                    "USER", existing.getUserId(), null, ip, userAgent, Map.of());
            throw new LedgerflowException(ErrorCode.UNAUTHENTICATED, "Refresh token revoked", false);
        }
        if (existing.getExpiresAt().isBefore(Instant.now())) {
            throw new LedgerflowException(ErrorCode.UNAUTHENTICATED, "Refresh token expired", false);
        }

        UserEntity user = userRepository.findById(existing.getUserId())
                .orElseThrow(() -> new LedgerflowException(ErrorCode.UNAUTHENTICATED, "User not found", false));

        String newRawRefresh = generateOpaqueToken();
        UUID newId = UuidGenerator.nextV7();
        Instant now = Instant.now();
        existing.setRevokedAt(now);
        existing.setReplacedBy(newId);
        refreshTokenRepository.save(existing);

        refreshTokenRepository.save(new RefreshTokenEntity(
                newId, user.getId(), sha256Hex(newRawRefresh), now.plusSeconds(refreshTtlSeconds), now
        ));

        AuthPrincipal principal = new AuthPrincipal(
                user.getId(), null, user.getMerchantId(), user.getCustomerId(),
                user.getRole(), user.getEmail(), "COOKIE");
        String access = jwtService.issueAccessToken(principal);
        return new LoginTokens(toDto(user), access, newRawRefresh);
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }
        refreshTokenRepository.findByTokenHash(sha256Hex(rawRefreshToken)).ifPresent(rt -> {
            if (rt.getRevokedAt() == null) {
                rt.setRevokedAt(Instant.now());
                refreshTokenRepository.save(rt);
            }
        });
    }

    @Transactional(readOnly = true)
    public UserDto getUser(UUID userId) {
        return userRepository.findById(userId)
                .map(this::toDto)
                .orElseThrow(() -> new LedgerflowException(ErrorCode.NOT_FOUND, "User not found", false));
    }

    @Transactional(readOnly = true)
    public Page<UserDto> listUsers(UUID merchantIdOrNull, Pageable pageable) {
        if (merchantIdOrNull != null) {
            return userRepository.findByMerchantId(merchantIdOrNull, pageable).map(this::toDto);
        }
        return userRepository.findAll(pageable).map(this::toDto);
    }

    private String issueRefreshToken(UUID userId) {
        String raw = generateOpaqueToken();
        Instant now = Instant.now();
        refreshTokenRepository.save(new RefreshTokenEntity(
                UuidGenerator.nextV7(),
                userId,
                sha256Hex(raw),
                now.plusSeconds(refreshTtlSeconds),
                now
        ));
        return raw;
    }

    private String generateOpaqueToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private UserDto toDto(UserEntity e) {
        return new UserDto(e.getId(), e.getMerchantId(), e.getCustomerId(),
                e.getEmail(), e.getRole(), e.getStatus(), e.getCreatedAt());
    }
}
