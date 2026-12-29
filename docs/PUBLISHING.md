# Publishing to Maven Central

## Namespace

Verified namespace on Sonatype Central Portal: **`in.infusers.library`** — exact string, not just `in.infusers`.

Central requires a published groupId to equal the verified namespace or be a sub-package of it (`in.infusers.library.*`). It does **not** extend to sibling prefixes — `in.infusers.ratelimit` was rejected with `Namespace 'in.infusers.ratelimit' is not allowed` even though `in.infusers.library` was verified on the same account, because `in.infusers` itself was never separately verified. If a future module needs a new groupId, it must literally start with `in.infusers.library`.

## Account

- Central Portal username: `infuser`
- GPG signing key: `0xB239A086FC8D59CB` (see `<keyname>` in `pom.xml`) — rotated 2026-08-30; if the Jenkins `gpg-public-key`/`gpg-private-key` credentials are ever rotated again, update this and `pom.xml` together, or signing fails with `gpg: skipped "<keyname>": No secret key`

Credentials live in Jenkins, not here:

| Jenkins credential ID | Type | Used for |
|---|---|---|
| `sonatype-maven-central-login` | username/password | Central Portal User Token (not the account login password) |
| `gpg-public-key` | file | imported before signing |
| `gpg-private-key` | file | imported before signing |
| `gpg-key-passphrase` | string | unlocks the private key during `gpg:sign` |

## Publish flow (`Jenkinsfile_Promote`)

1. Bump `<version>` in `pom.xml` first. The "Version check in Maven Central" stage hard-fails the build if that version already exists — Central publishes are immutable, there's no overwrite.
2. Must run with `-Pprod`. The `dev` profile is `activeByDefault=true` with `skipSigning=true` — a plain `mvn deploy` (no profile flag) will build and upload successfully but silently skip GPG signing, and Central rejects the deployment with `Missing signature for file: ...` on all four artifacts (jar, pom, sources, javadoc).
3. `central-publishing-maven-plugin` has `autoPublish=true` set. Once Central finishes validating the uploaded bundle, it publishes automatically — no manual "Publish" click needed on central.sonatype.com. Status flow: `PUBLISHING` → `PUBLISHED`, usually within a few minutes. Don't click **Drop** on a deployment unless you actually want to cancel it.

## 0.1.0 → 0.1.1 — startup-crash bug, fixed

0.1.0 shipped with zero tests. Writing a test suite afterward (45 tests, JUnit5 + Mockito + Spring's `ApplicationContextRunner`) surfaced a real bug: `NoOpRateLimitEventListener`/`NoOpSecurityAlertListener` were `@Component`-scanned classes with class-level `@ConditionalOnMissingBean`. Confirmed via a bare `AnnotationConfigApplicationContext` probe that this never actually registers the bean — **even with zero competing beans**. Any 0.1.0 consumer that doesn't supply its own `RateLimitEventListener`/`SecurityAlertListener` bean gets `UnsatisfiedDependencyException` at startup.

Fixed in 0.1.1: both no-op defaults moved to explicit `@Bean @ConditionalOnMissingBean` methods inside `RateLimitAutoConfiguration`, alongside the existing `endpointNormalizer` bean method. Verified working via the same `ApplicationContextRunner` test.

**0.1.0 can't be patched in place — Central publishes are immutable.** If anything is still pinned to 0.1.0, bump to `0.1.1` or later. infusers-library was never affected (it always supplied its own listener beans), but any zero-config consumer would be.

Lesson for future starters built on this pattern: conditional-default beans must be `@Bean` methods in the autoconfiguration class, never `@Component` + class-level `@Conditional*`.

## 0.1.2 → 0.1.3 — counter key without TTL blocked its caller for good, fixed

Up to 0.1.2, `RateLimitingService.isAllowed()` ran `INCR` and then, only when the count was 1, a separate `EXPIRE`. If that second call was ever lost (exception, timeout, restart between the two calls), the key had no TTL, kept counting forever and blocked that caller permanently. On 2026-12-08 (IST) a stage counter key (`ratelimit:ip_security:<ip>`) was found at `ttl=-1` with count 13,859: it had blocked our own uptime monitor with 429s for about 2 days and kept firing breach alerts. Prod ran the same code.

Fixed in 0.1.3: one Lua script (`INCREMENT_WITH_EXPIRY_LUA`, run with `StringRedisTemplate.execute(RedisScript, …)`, EVALSHA with EVAL fallback) does the `INCR` and sets `PEXPIRE` when the count is 1 **or** `PTTL` is -1. Increment and expiry are atomic, and a key already stuck without a TTL gets one on its next hit, so it heals itself after one window. Method signature and limits are unchanged; the window is now applied in milliseconds (`Duration.toMillis()`) instead of whole seconds, so sub-second windows no longer round down to 0.

Rollout: consumers get the starter through `infusers-library`'s pin, so bump that first (see `docs/TEST_BACKLOG.md` for the test gap this left).

## 0.1.3 → 0.1.4 — own admin APIs no longer count as scanner traffic

Up to 0.1.3, `IPSecurityRateLimitFilter` flagged a request as suspicious (the `suspicious-threshold`, 20/min by default, instead of `max-requests-per-minute`) when its URI **contained** `/admin` anywhere. That matched the consumers' own admin APIs (`/api/v1/infuser/org/admin/...`, `/api/v1/infuser/quotes/admin/dashboard/...`, `/api/v1/infuser/admin/actuator/...`), so an admin using the dashboard (about 13 calls on load plus a 30 s refresh) got 429s and "Suspicious / Bot" breach alerts on stage and prod.

Fixed in 0.1.4: `/admin` is a probe only at the start of the app path (after the context path): `/admin`, `/admin/x`, `/admin.php`, `/administrator`, `/adminer` and `/admin;jsessionid=…` are still flagged, `/api/.../admin/...` is not. Repeated slashes are collapsed first, so `//admin` is flagged too. `/.env`, `/wp-admin` and `/phpmyadmin` still match anywhere. All path and user-agent matching is now case-insensitive (`Locale.ROOT`), so `/ADMIN` and `/WP-Admin` are flagged too. The user-agent rules are unchanged.

Impact: admin APIs move from the 20/min bucket to the normal per-IP limit and stay under `RateLimitingFilter`'s per-route limit. Consumers register Spring Security at its default order (-100), ahead of this filter (order 1), so unauthenticated probes of protected paths get 401/403 from Spring Security and never reach the URI rule; it mostly affected signed-in callers. No config change is needed in consumers.

Rollout: as for 0.1.3, through `infusers-library`'s pin. 0.1.3 was never published to Central; 0.1.4 includes it.

## 0.2.0 → 0.2.1 — the IP limiter counts requests that Spring Security refuses

Up to 0.2.0, `IPSecurityRateLimitFilter` had order 1, behind Spring Security (-100). A request that security answered with 401 or 403 never reached it, so it was not counted, blocked or alerted on. It now has order -101 (`IPSecurityRateLimitFilter.ORDER`). `RateLimitingFilter` is unchanged at order 2.

What a consumer may notice:

- Refused requests now use up the per-IP limit, and going over it raises the event and alert hooks.
- CORS preflights are counted in their own bucket, with the same limit.
- A 429 gets its CORS headers from the `corsConfigurationSource` bean or Spring MVC's mappings. An app that configures CORS only another way (its own `CorsFilter` bean, or a source set inline on `HttpSecurity`) sends the 429 without them.
- An app that moved Spring Security with `spring.security.filter.order` must keep it above -101.

No property changes. Rollout: bump the pin in `infusers-library` after 0.2.1 is on Central.

## Tests

132 tests (JUnit5 + Mockito + AssertJ, Spring's `ApplicationContextRunner`, and one test class on embedded Tomcat with Spring Security), as of 0.2.1. `mvn test` requires JDK 17 or 21 — Mockito's inline mock maker doesn't yet support JDK 25's bytecode on this machine's toolchain; `JAVA_HOME=$(/usr/libexec/java_home -v 17) mvn test` works around it.

Tests run on every `stage` push (`Jenkinsfile` → `BuildUtils.mvnInstall(..., 'dev')`, no skip flag for non-prod profiles). They do **not** run during the actual Promote/publish step — both `mvnInstall(..., 'prod')` and the final `mvn deploy` pass `-DskipTests`/`-Dmaven.test.skip=true`, trusting that the dev pipeline already gated the commit being promoted.

## Config that lives outside this repo

This repo has no knowledge of any specific consumer's environment — don't hardcode real values here.

- Admin email recipients for a `SecurityAlertListener` implementation are an infusers-library-side concern, configured via `infusers.contact.admin-email` in `infusers-shared-config-repo` (`config/application.properties`), not in this repo.
- `infusers-library` is the reference consumer: it implements `RateLimitEventListener`/`SecurityAlertListener` itself (`com.infusers.core.ratelimit.AuditRateLimitEventListener`, `EmailSecurityAlertListener`) to route events into its existing audit-trail and email infra. Use that as the template for wiring this starter into another internal-infra-aware project.

## Pattern for extracting future modules out of infusers-library

1. Copy the classes into the new repo.
2. Replace any call into infusers-library-internal infra (audit service, email utility, custom logger, etc.) with a small pluggable listener interface owned by the new repo.
3. Provide a no-op default implementation (`@ConditionalOnMissingBean`) so the new repo works standalone with zero config.
4. Back in infusers-library, implement that listener interface to forward into the real internal infra — this is what preserves existing production behavior (audit logging, email alerts) after the swap.

## 0.1.4 → 0.1.5 — encoded URLs and overlapping rules could pick the wrong limit

Up to 0.1.4, `RateLimitingFilter` compared its rules with `getRequestURI()` as the caller sent it, while the application routes on the decoded path. `/users/reset%2Dpassword` reached the password-reset endpoint but missed the `users_reset-password` rule and took the broader `users` limit, and every new spelling also got a new counter. The `;name=value` path parameters did the same, and `%61dmin` escaped the suspicious-path check. Separately, the first matching prefix in a `HashMap` won, so a broad rule could shadow a route's own (`chat_ask` over `chat_ask_file`).

Fixed in 0.1.5: `PathCanonicalizer` gives both filters one spelling per path (see README), and the longest matching prefix wins. No property or API change.

Impact: a config with overlapping prefixes now always applies the more specific rule, which can be stricter or looser than what it got before. Counter keys for paths containing those spellings change once; other keys are unchanged.

Rollout: as for 0.1.3, through `infusers-library`'s pin.

## 0.1.5 → 0.1.6 — Spring Boot 3.3.4 → 3.5.16

Dependency versions only; no code, property or API change. 3.5.16 is the last open-source 3.x release, and open-source support for 3.5 ended on 2026-06-30.

Known advisories in the compile-scope dependencies an app gets with this starter, from [OSV](https://osv.dev) on 2026-12-27 (IST). The `provided` servlet API has none, and `test` dependencies never reach consumers. mvnrepository.com counts on its own basis, so its figure can differ.

| App setup | 0.1.5 | 0.1.6 |
|---|---|---|
| No Spring Boot parent or BOM (resolved from Maven Central) | 39 | 15 |
| `spring-boot-dependencies` 3.5.16 applied | 10 | 10 |

The BOM imported in this POM sets versions for the starter's direct dependencies only. Netty and Reactor arrive through Lettuce, which declares its own, so an app without a BOM gets older ones than this repo's build does. Check a release from a new consumer project, not from `mvn dependency:list` in this repo.

| Still open in 0.1.6, no BOM | Advisories | With the 3.5.16 BOM |
|---|---|---|
| `netty-handler` 4.1.118 | CVE-2026-44249, CVE-2026-45416, CVE-2026-50010, CVE-2026-75595 (critical), CVE-2026-75596 | 75595 and 75596 remain |
| `netty-codec` 4.1.118 | CVE-2025-58057, CVE-2026-42583, CVE-2026-59901 | 59901 remains |
| `spring-web`, `spring-beans` 6.2.19 | CVE-2026-47889, CVE-2026-59281, CVE-2026-59282 | same |
| `spring-boot-autoconfigure` 3.5.16 | CVE-2026-59414 (critical) | same |
| `reactor-core` 3.6.6 | CVE-2026-47857, CVE-2026-47863 | same (3.7.19) |
| `log4j-api` 2.24.3 | CVE-2026-49844 | same |

## 0.1.6 → 0.2.0 — Spring Boot 3.5.16 → 4.1.4

Targets Spring Boot 4.1 (the version `infusers-library` runs); no code, property or API change. Two unused Testcontainers test dependencies were removed: the 4.1 BOM no longer manages those artifact names. `netty-handler`, `netty-resolver-dns` and `reactor-core` are now direct dependencies (see below).

**Spring Boot 3.x is not supported: 3.x apps stay on 0.1.6.** A smoke app on the 3.5.16 parent did load 0.2.0's beans and enforce both filters' limits (2026-12-27 IST), but the unit tests were not run on 3.x and nothing keeps it working, so do not claim it.

The packaged jar was checked in a throwaway app on embedded Tomcat with a real Redis, both on the 4.1.4 parent and with no parent or BOM: all beans loaded from the jar and both filters returned 429 at their limits.

Known advisories, measured as for 0.1.6 (OSV, 2026-12-27 IST) from a new consumer project resolved into an empty Maven repo. The last row uses the Boot version each release was built with.

| App setup | 0.1.6 | 0.2.0 |
|---|---|---|
| No Spring Boot parent or BOM | 15 | 0 |
| Spring Boot parent or `spring-boot-dependencies` (3.5.16 / 4.1.4) | 10 | 0 |

**Why Netty and Reactor are declared.** The starter does not call them: they reach an app through Lettuce, which declares Netty 4.2.13 and Reactor 3.6.6, and without a BOM those gave 11 advisories (one critical). Declaring `netty-handler`, `netty-resolver-dns` and `reactor-core` with no version lets the BOM import supply it, so a no-BOM app gets the same artifacts with every Netty module on 4.2.22 and `reactor-core` 3.8.10. An app's own BOM or declarations still win. Two limits: a no-BOM app keeps those versions until the next starter release, so re-measure at each release; and if another library in such an app brings its own Netty, Maven's nearest-wins can mix Netty module versions (not tested) — importing a Netty or Boot BOM fixes that.

Rollout: `infusers-library` still pins 0.1.5; bump it to 0.2.0 after the version is on Central.

