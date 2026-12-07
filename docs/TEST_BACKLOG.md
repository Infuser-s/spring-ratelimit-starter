# Test Backlog — spring-ratelimit-starter

Open test gaps only; a row is removed once covered. Index of the tests that exist: [TESTS.md](TESTS.md).

| ID | Title | Priority | Status | Doc | Type |
|----|-------|----------|--------|-----|------|
| TB-01 | Redis integration test for `RateLimitingService`'s Lua script (first hit sets TTL, key with `ttl=-1` healed, mid-window hit keeps its TTL, counts above the limit block) against a real Redis, e.g. Testcontainers with `disabledWithoutDocker = true` | High | Open | [PUBLISHING.md](PUBLISHING.md#012--013--counter-key-without-ttl-blocked-its-caller-for-good-fixed) | integration |

## Notes

- **0.1.3 (2026-12-08 IST):** `RateLimitingServiceTest` now mocks `StringRedisTemplate.execute(RedisScript, …)` instead of `opsForValue().increment()` + `expire()`. It covers the first request, under, at and over the limit, a null script result, that no separate `INCR`/`EXPIRE` call is made, and that the script holds the heal clause (`count == 1 or PTTL == -1`). Mocks cannot run Lua, so the script itself was checked by hand against a local Redis 8.12 with `redis-cli EVAL`: first hit → TTL set; key preset with no TTL and count 13,859 → 13,860 with a 60 s TTL; key at count 3 with 5 s left → count 4, TTL not extended. TB-01 is that check, automated. Testcontainers was not added in 0.1.3 because the dev Mac has no Docker, so the test would only ever be skipped locally; decide where it runs (Jenkins agent with Docker) before adding it.
