package com.ledgerflow.api;

import com.ledgerflow.auth.*;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private static final SecureRandom RANDOM = new SecureRandom();

    public record RegisterRequest(String email, String password, String merchant_name) {}
    public record LoginRequest(String email, String password) {}

    private final AuthService authService;
    private final RateLimitService rateLimitService;
    private final boolean cookieSecure;
    private final long accessTtl;
    private final long refreshTtl;

    public AuthController(AuthService authService,
                          RateLimitService rateLimitService,
                          @Value("${ledgerflow.jwt.cookie-secure:false}") boolean cookieSecure,
                          @Value("${ledgerflow.jwt.access-ttl-seconds:600}") long accessTtl,
                          @Value("${ledgerflow.jwt.refresh-ttl-seconds:604800}") long refreshTtl) {
        this.authService = authService;
        this.rateLimitService = rateLimitService;
        this.cookieSecure = cookieSecure;
        this.accessTtl = accessTtl;
        this.refreshTtl = refreshTtl;
    }

    @PostMapping("/register")
    public ResponseEntity<Map<String, Object>> register(@RequestBody RegisterRequest req,
                                                        HttpServletRequest httpReq) {
        rateLimitService.checkLimit("register:" + httpReq.getRemoteAddr(), 5, Duration.ofMinutes(1), true);
        UserDto user = authService.registerMerchant(req.email(), req.password(), req.merchant_name());
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "user_id", user.id(),
                "merchant_id", user.merchantId(),
                "email", user.email()
        ));
    }

    @PostMapping("/login")
    public ResponseEntity<UserDto> login(@RequestBody LoginRequest req,
                                         HttpServletRequest httpReq,
                                         HttpServletResponse httpRes) {
        rateLimitService.checkLimit("login:" + httpReq.getRemoteAddr(), 5, Duration.ofMinutes(1), true);
        AuthService.LoginTokens tokens = authService.login(
                req.email(), req.password(), httpReq.getRemoteAddr(), httpReq.getHeader("User-Agent"));
        setAuthCookies(httpRes, tokens.accessToken(), tokens.refreshToken());
        return ResponseEntity.ok(tokens.user());
    }

    @PostMapping("/refresh")
    public ResponseEntity<UserDto> refresh(HttpServletRequest httpReq, HttpServletResponse httpRes) {
        String rawRefresh = readCookie(httpReq, "refresh_token");
        AuthService.LoginTokens tokens = authService.refresh(
                rawRefresh, httpReq.getRemoteAddr(), httpReq.getHeader("User-Agent"));
        setAuthCookies(httpRes, tokens.accessToken(), tokens.refreshToken());
        return ResponseEntity.ok(tokens.user());
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest httpReq, HttpServletResponse httpRes) {
        authService.logout(readCookie(httpReq, "refresh_token"));
        clearCookie(httpRes, "access_token");
        clearCookie(httpRes, "refresh_token");
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/csrf")
    public ResponseEntity<Map<String, String>> csrf(HttpServletResponse httpRes) {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        ResponseCookie cookie = ResponseCookie.from("csrf_token", token)
                .httpOnly(false)
                .secure(cookieSecure)
                .sameSite("Lax")
                .path("/")
                .maxAge(Duration.ofDays(1))
                .build();
        httpRes.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
        return ResponseEntity.ok(Map.of("csrf_token", token));
    }

    @GetMapping("/me")
    public ResponseEntity<UserDto> me() {
        AuthPrincipal principal = SecurityUtils.currentPrincipal();
        if (principal.userId() == null) {
            return ResponseEntity.ok(new UserDto(null, principal.merchantId(), null,
                    principal.email(), principal.role(), "ACTIVE", null));
        }
        return ResponseEntity.ok(authService.getUser(principal.userId()));
    }

    private void setAuthCookies(HttpServletResponse res, String access, String refresh) {
        res.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from("access_token", access)
                .httpOnly(true).secure(cookieSecure).sameSite("Lax").path("/")
                .maxAge(Duration.ofSeconds(accessTtl)).build().toString());
        res.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from("refresh_token", refresh)
                .httpOnly(true).secure(cookieSecure).sameSite("Strict").path("/api/v1/auth")
                .maxAge(Duration.ofSeconds(refreshTtl)).build().toString());
    }

    private void clearCookie(HttpServletResponse res, String name) {
        res.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(name, "")
                .httpOnly(true).secure(cookieSecure).path("/").maxAge(0).build().toString());
    }

    private String readCookie(HttpServletRequest req, String name) {
        Cookie[] cookies = req.getCookies();
        if (cookies == null) return null;
        for (Cookie c : cookies) {
            if (name.equals(c.getName())) return c.getValue();
        }
        return null;
    }
}
