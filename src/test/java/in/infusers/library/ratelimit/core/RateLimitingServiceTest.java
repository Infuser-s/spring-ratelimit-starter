package in.infusers.library.ratelimit.core;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import in.infusers.library.ratelimit.config.RateLimitStarterProperties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RateLimitingServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private RateLimitEventListener eventListener;

    private RateLimitingService service;

    @BeforeEach
    void setUp() {
        service = new RateLimitingService(redisTemplate, new RateLimitStarterProperties(), eventListener);
    }

    private static final String KEY = "ratelimit:key1";
    private static final String ONE_MINUTE_MILLIS = "60000";

    private void givenScriptReturns(Long count) {
        when(redisTemplate.execute(eq(RateLimitingService.INCREMENT_WITH_EXPIRY_SCRIPT),
                eq(List.of(KEY)), eq(ONE_MINUTE_MILLIS))).thenReturn(count);
    }

    @Test
    void firstRequestInWindowIsAllowedAndPassesWindowToScript() {
        givenScriptReturns(1L);

        assertThat(service.isAllowed("key1", 5, Duration.ofMinutes(1))).isTrue();
        verify(redisTemplate).execute(RateLimitingService.INCREMENT_WITH_EXPIRY_SCRIPT,
                List.of(KEY), ONE_MINUTE_MILLIS);
    }

    @Test
    void allowsRequestUnderLimit() {
        givenScriptReturns(4L);

        assertThat(service.isAllowed("key1", 5, Duration.ofMinutes(1))).isTrue();
    }

    @Test
    void allowsRequestExactlyAtLimit() {
        givenScriptReturns(5L);

        assertThat(service.isAllowed("key1", 5, Duration.ofMinutes(1))).isTrue();
    }

    @Test
    void blocksRequestOverLimit() {
        givenScriptReturns(6L);

        assertThat(service.isAllowed("key1", 5, Duration.ofMinutes(1))).isFalse();
    }

    @Test
    void blocksWhenScriptReturnsNull() {
        givenScriptReturns(null);

        assertThat(service.isAllowed("key1", 5, Duration.ofMinutes(1))).isFalse();
    }

    @Test
    void neverUsesSeparateIncrementOrExpireCalls() {
        givenScriptReturns(1L);

        service.isAllowed("key1", 5, Duration.ofMinutes(1));

        verify(redisTemplate, never()).opsForValue();
        verify(redisTemplate, never()).expire(any(), anyLong(), any(TimeUnit.class));
        verify(redisTemplate, never()).expire(any(), any(Duration.class));
    }

    @Test
    void scriptIncrementsAndExpiresAtomicallyAndHealsKeysWithoutTtl() {
        // Regression for the 2026-12-08 stage incident: a counter key with ttl=-1 kept
        // counting forever and blocked its IP. The script must set the expiry on the
        // first hit AND whenever the key has no TTL (PTTL == -1), in the same call.
        RedisScript<Long> script = RateLimitingService.INCREMENT_WITH_EXPIRY_SCRIPT;

        assertThat(script.getResultType()).isEqualTo(Long.class);
        assertThat(script.getScriptAsString())
                .contains("redis.call('INCR', KEYS[1])")
                .contains("count == 1 or redis.call('PTTL', KEYS[1]) == -1")
                .contains("redis.call('PEXPIRE', KEYS[1], ARGV[1])")
                .contains("return count");
    }

    @Test
    void logRateLimitEventForwardsToListener() {
        service.logRateLimitEvent("API_PATH", "/foo", "exceeded", "1.2.3.4", "curl");

        verify(eventListener).onRateLimitEvent("API_PATH", "/foo", "exceeded", "1.2.3.4", "curl");
    }

    @Test
    void threeArgOverloadPassesNullsForIpAndUserAgent() {
        service.logRateLimitEvent("API_PATH", "/foo", "exceeded");

        verify(eventListener).onRateLimitEvent("API_PATH", "/foo", "exceeded", null, null);
    }
}
