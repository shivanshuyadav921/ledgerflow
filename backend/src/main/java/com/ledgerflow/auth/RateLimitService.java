package com.ledgerflow.auth;

import com.ledgerflow.shared.ErrorCode;
import com.ledgerflow.shared.LedgerflowException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Service
public class RateLimitService {

    private final StringRedisTemplate redisTemplate;
    private final boolean enabled;

    public RateLimitService(StringRedisTemplate redisTemplate,
                            @Value("${ledgerflow.rate-limit.enabled:true}") boolean enabled) {
        this.redisTemplate = redisTemplate;
        this.enabled = enabled;
    }

    /**
     * Enforces a fixed-window rate limit.
     * @param failClosed true for login/register (503 if Redis is down), false for other endpoints (fail open).
     */
    public void checkLimit(String bucketKey, int maxRequests, Duration window, boolean failClosed) {
        if (!enabled) {
            return;
        }
        try {
            String key = "rl:" + bucketKey;
            Long count = redisTemplate.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redisTemplate.expire(key, window);
            }
            if (count != null && count > maxRequests) {
                throw new LedgerflowException(ErrorCode.RATE_LIMITED,
                        "Rate limit exceeded. Try again later.", true,
                        java.util.Map.of("limit", maxRequests), (int) window.toSeconds());
            }
        } catch (LedgerflowException e) {
            throw e;
        } catch (Exception e) {
            if (failClosed) {
                throw new LedgerflowException(ErrorCode.DEPENDENCY_UNAVAILABLE,
                        "Rate limit backend unavailable", true);
            }
            // Fail open for non-login endpoints when Redis is down
        }
    }
}
