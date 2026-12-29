# spring-ratelimit-starter

> Part of Infusers — platform docs, architecture and roadmap: [infusers-meta](https://github.com/Infuser-s/infusers-meta).

Redis-backed rate limiting for Spring Boot — per-route limits, IP-level security filtering, pluggable event/alert hooks. Auto-configures via Spring Boot's standard autoconfiguration mechanism; no `@Import` or manual bean wiring needed.

## What it does

- **`IPSecurityRateLimitFilter`** (servlet filter, order -101) — blocks abusive IPs before they reach your app. It runs just ahead of Spring Security (default order -100), so requests refused for a bad token or missing permission are counted and blocked too. Browser preflights are counted apart, with the same limit. A 429 carries your CORS headers when CORS is configured through a `corsConfigurationSource` bean or Spring MVC's mappings. Whitelists by IP, exempt user agents, or an internal API key header. Flags suspicious traffic (missing user agent, known scanner agents, scanner probe paths: `/admin` at the root of the app path, `/.env`, `/wp-admin`, `/phpmyadmin` anywhere) for a tighter threshold. An app's own nested admin APIs (`/api/v1/x/admin/...`) are not flagged.
- **`RateLimitingFilter`** (servlet filter, order 2) — per-route limits, configured by path prefix; when several prefixes match, the longest one wins. Dynamic segments (`/users/42`, `/users/43`) normalize to one bucket (`/users/{variable}`) so you don't need a rule per ID.
- **One spelling per path** — both filters compare the path after removing `;` path parameters, collapsing repeated slashes and decoding percent escapes of letters, digits and `- . _ ~ @ +`, so `/reset%2Dpassword` gets the same rule and bucket as `/reset-password`. Other escapes are left as sent.
- **`RateLimitingService`** — the underlying Redis counter (one atomic Lua script: `INCR` + `PEXPIRE` on the first hit, or whenever the key has no TTL), usable directly if you need rate limiting outside the two filters.
- **`SecurityAlertService`** — cooldown-gated breach notifications (one alert per key per hour), routed through your own `SecurityAlertListener`.

## Install

```xml
<dependency>
    <groupId>in.infusers.library</groupId>
    <artifactId>spring-ratelimit-starter</artifactId>
    <version>0.2.1</version>
</dependency>
```

Needs Java 17 or later and Spring Boot 4.1; built and tested against Spring Boot 4.1.4. **Spring Boot 3.x is not supported by 0.2.x: stay on 0.1.6.** If your app uses the Spring Boot parent or BOM, it decides which Spring, Netty, Lettuce and logging versions you get. Without either, this starter's BOM sets only its direct dependencies; Netty and Reactor are declared directly, so you get Spring Boot 4.1.4's versions of them, not the older ones Lettuce declares. Other deeper dependencies are what their own libraries declare. Import `spring-boot-dependencies` to get newer patch releases without waiting for a new starter.

Requires a `StringRedisTemplate` bean on the classpath (e.g. `spring-boot-starter-data-redis`) — autoconfiguration is conditional on it.

## Configure

```yaml
infusers:
  ratelimit:
    key-prefix: "myapp:ratelimit:"        # default: "ratelimit:"
    excluded-paths:                        # paths exempt from dynamic-segment normalization
      - /version
      - /swagger-ui
    rules:
      paths:
        users_login:                       # underscores become slashes: /users/login
          limit: 10
          duration: 1m
        admin:
          limit: -1                        # -1 = unlimited
          duration: 1m
    ip:
      max-requests-per-minute: 100
      suspicious-threshold: 20
      whitelisted-ips:
        - 127.0.0.1
      exempt-user-agents:
        - InternalHealthCheck
      internal-tools:
        api-key-header: X-Internal-API-Key
        valid-api-keys:
          - your-internal-key
      trusted-proxies:            # required to make whitelisting/rate-limiting IP-aware at all
        - 127.0.0.1               # behind a reverse proxy — see note below
```

### `trusted-proxies` — read this before deploying behind any reverse proxy

`whitelisted-ips`/`whitelisted-cidrs` and the per-route rate limiter key requests by the
caller's IP. If your app sits behind a reverse proxy (nginx, a load balancer, Cloudflare, …),
the only IP this library sees directly is the proxy's own — the real client IP arrives via the
`X-Forwarded-For`/`X-Real-IP` headers instead, and **those headers are just as easy for an
attacker to set as the proxy is**. Without `trusted-proxies` configured, this library does the
safe thing and ignores those headers entirely, using the raw connection address — which means
every request behind a proxy is (correctly, if unhelpfully) treated as coming from the proxy
itself.

Set `trusted-proxies` to the proxy's own IP (or CIDR range) to opt in: the header is honored
**only** when the immediate connection is from an address in this list. A client that isn't
connecting through your proxy — including one that sends
`X-Forwarded-For: 127.0.0.1` directly, matching the `whitelisted-ips` example above — is not
affected by this setting and cannot spoof its way past the whitelist or the rate limiter. Leave
`trusted-proxies` empty (the default) if you have no reverse proxy in front of this app, or if
your proxy already strips inbound `X-Forwarded-For`/`X-Real-IP` headers before adding its own.

## Wire up your own alerting

By default, breaches and rate-limit events just log via SLF4J (`NoOpSecurityAlertListener`, `NoOpRateLimitEventListener`). Register your own bean to route them anywhere else:

```java
@Component
public class EmailSecurityAlertListener implements SecurityAlertListener {
    @Override
    public void onAlert(String subject, String body) {
        // send email, Slack, PagerDuty, whatever
    }
}

@Component
public class AuditRateLimitEventListener implements RateLimitEventListener {
    @Override
    public void onRateLimitEvent(String type, String identifier, String reason, String ipAddress, String userAgent) {
        // forward to your audit/observability system
    }
}
```

Registering either bean overrides the no-op default — `@ConditionalOnMissingBean` backs off automatically.

## License

Apache License 2.0 — see [LICENSE](LICENSE).
