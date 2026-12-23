# LITHE Phase 4 — Security API Contract

Status: Implemented and verified.

## Module

`lithe-security` depends on `lithe-common`, `lithe-config`, `lithe-web`.
ArchUnit verifies it does not depend on core, DI, router, HTTP API, JSON, starter, Jackson, Netty or YAML.

## Public API (`io.lithe.security`)

- `Principal(String name, Set<String> authorities)`: immutable principal; `hasAuthority(String)`.
- `SecurityContext`: immutable per-request context; `anonymous()`, `authenticated(Principal)`, `isAuthenticated()`, `principal()`, `name()`, `authorities()`, `hasAuthority(String)`.
- `SecurityContextHolder`: ThreadLocal access with `current()`; middleware always clears in `finally`. Not global mutable authentication state.
- `Authenticator`: `Optional<Principal> authenticate(RequestContext)`.
- `AuthorizationPolicy`: `boolean isAllowed(SecurityContext, RequestContext)`.
- `SecurityConfig`: `@ConfigObject(prefix = "lithe.security")` record; fields:
  - `securityHeaders` (default true)
  - `corsAllowedOrigins` (default empty)
  - `corsAllowedMethods` (default GET, POST, PUT, PATCH, DELETE, OPTIONS, HEAD)
  - `corsAllowedHeaders` (default `*`)
  - `corsAllowCredentials` (default false; rejected with wildcard origin)
  - `csrfEnabled` (default false)
  - `csrfHeaderName` (default `X-CSRF-Token`)
  - `csrfCookieName` (default `XSRF-TOKEN`)
  - immutable, validated, bindable through `Config.bind(SecurityConfig.class, "lithe.security")`.
- `SecurityMiddleware implements Middleware` with builder.

## Behavior

- Security headers on all responses passing through middleware: `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`.
- CORS: allowed origin matching; supports credentials with exact origin; `Vary: Origin`; preflight `OPTIONS` returns 204 with Allow-Methods/Allow-Headers; disallowed preflight returns 403.
- CSRF: double-submit cookie/header equality for unsafe methods when enabled; missing/mismatch returns 403.
- Authentication runs after CORS/CSRF; sets request-scoped `SecurityContext`.
- Authorization denial returns 401 when anonymous, 403 when authenticated but not allowed; default JSON body `{status, code, message}` with code `UNAUTHORIZED`/`FORBIDDEN`.
- Web middleware runs around routing dispatch, so security headers/CORS apply to matched routes, automatic OPTIONS, 404 and 405 responses.
- Thread-local context is isolated per request/thread and cleared in `finally`.
## Full Phase 4 Additions

### Password hashing
- `PasswordEncoder` SPI: `encode(CharSequence)`, `matches(CharSequence, String)`.
- `Pbkdf2PasswordEncoder`: PBKDF2-HMAC-SHA256, random 16-byte salt, default 120,000 iterations (minimum 10,000), 256-bit key, constant-time comparison, self-describing format `pbkdf2_sha256$iterations$salt$hash`.

### JWT
- `JwtConfig` builder: UTF-8 secret >= 32 bytes, issuer, default TTL.
- `JwtClaims`: immutable subject/issuer/issuedAt/expiresAt/additional claims plus `authorities()`.
- `JwtService` SPI and `HmacJwtService` HS256 implementation using the LITHE JSON SPI and injectable `Clock`.
- Verification checks signature (constant-time), header (HS256/JWT), issuer, expiry, and rejects malformed, tampered or expired tokens with `LitheSecurityException` reasons.
- `JwtAuthenticator` resolves `Authorization: Bearer ...` into `Principal` with authorities.

### Session
- `Session`: thread-safe attributes, timestamps, expiry, invalidation.
- `SessionRepository` SPI and bounded `InMemorySessionRepository` (secure random IDs, expiry cleanup, oldest-session eviction).
- `SessionContextHolder`: request-thread scoped current session, cleared in `finally`.
- `SessionMiddleware`: loads/creates session by cookie, issues `Set-Cookie: LITHE_SESSION=...; Path=/; HttpOnly; SameSite=Lax` (optional Secure), deletes invalidated sessions.

### Rate limiting
- `RateLimitConfig(maxRequests, window)`.
- `RateLimiter` SPI and thread-safe `FixedWindowRateLimiter` with bounded key cardinality and expiry eviction.
- `RateLimitMiddleware`: per-key fixed window, custom key resolver, returns 429 JSON `{status:429, code:"RATE_LIMITED", message:"Too many requests"}` and `Retry-After`.

### Middleware and security errors
- Middleware catches `LitheSecurityException` from authenticator and authorization policy, mapping authentication failures to 401 and authorization failures to 403.
- Security module may depend on the JSON SPI (`lithe-json`) for JWT payload encoding, never on Jackson or other implementations.
