package in.infusers.library.ratelimit.core;

import java.time.Duration;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import in.infusers.library.ratelimit.config.RateLimitStarterProperties;

/**
 * Redis-backed fixed-window rate limiter. One atomic script call per request:
 * INCR the counter and, on the first request in a window, PEXPIRE it so the
 * counter resets cleanly without a separate cleanup job.
 *
 * <p>The INCR and its expiry run in one Lua script so the expiry can never be
 * lost between two separate calls (exception, timeout, restart). A key found
 * without a TTL (left by an older non-atomic version) gets one on its next hit,
 * so it heals itself instead of blocking its caller forever.
 */
@Service
public class RateLimitingService {

    private static final Logger log = LoggerFactory.getLogger(RateLimitingService.class);

    /**
     * KEYS[1] = counter key, ARGV[1] = window in milliseconds. Returns the new count.
     * PTTL is -1 when the key exists without an expiry.
     */
    static final String INCREMENT_WITH_EXPIRY_LUA = """
            local count = redis.call('INCR', KEYS[1])
            if count == 1 or redis.call('PTTL', KEYS[1]) == -1 then
                redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            return count
            """;

    static final RedisScript<Long> INCREMENT_WITH_EXPIRY_SCRIPT =
            new DefaultRedisScript<>(INCREMENT_WITH_EXPIRY_LUA, Long.class);

    private final StringRedisTemplate redisTemplate;
    private final RateLimitStarterProperties properties;
    private final RateLimitEventListener eventListener;

    public RateLimitingService(StringRedisTemplate redisTemplate,
                                RateLimitStarterProperties properties,
                                RateLimitEventListener eventListener) {
        this.redisTemplate = redisTemplate;
        this.properties = properties;
        this.eventListener = eventListener;
    }

    public boolean isAllowed(String key, int maxRequests, Duration timeWindow) {
        String redisKey = properties.getKeyPrefix() + key;
        Long currentCount = redisTemplate.execute(INCREMENT_WITH_EXPIRY_SCRIPT,
                List.of(redisKey), String.valueOf(timeWindow.toMillis()));

        log.debug("isAllowed() key={} maxRequests={} timeWindow={} currentCount={}",
                key, maxRequests, timeWindow, currentCount);

        if (currentCount == null) {
            log.warn("isAllowed() -> increment returned null for key: {}", redisKey);
            return false;
        }
        return currentCount <= maxRequests;
    }

    public void logRateLimitEvent(String type, String identifier, String reason) {
        logRateLimitEvent(type, identifier, reason, null, null);
    }

    public void logRateLimitEvent(String type, String identifier, String reason, String ipAddress, String userAgent) {
        eventListener.onRateLimitEvent(type, identifier, reason, ipAddress, userAgent);
    }
}
