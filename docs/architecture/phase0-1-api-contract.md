# LITHE Phase 0 / Phase 1 — Public API Contract (Draft for Approval)

Status: Draft — waiting for project owner approval before Phase 0 coding.
Aligned with: README v1.0 + Architecture Rulings (README §25 items 38–51).

## 0. Global Conventions

- `groupId`: `io.lithe`
- `version`: `0.1.0-SNAPSHOT` (managed through `lithe-bom`)
- Base packages: `io.lithe.common`, `io.lithe.router`, `io.lithe.http`, `io.lithe.http.jdk`, `io.lithe.json`, `io.lithe.json.jackson`, `io.lithe.web`, `io.lithe.core`, `io.lithe.starter`.
- Nullability: unless a method explicitly says "nullable", parameters and return values are non-null. Passing null where non-null is required throws `NullPointerException` (or documented exception).
- Public API and internal implementation are separated; no JDK HttpServer, Netty, or Jackson type may appear in any public signature.
- Reader/writer objects for a single request (`HttpRequest`, `HttpResponse`, `RequestContext`, `ResponseContext`, `StreamingResponse`, `Next`) are valid only during the current request handler invocation and are not thread-safe.
- Router, codecs, configs, match results, descriptors and built applications are immutable/thread-safe as stated below.
- No module calls `System.getenv()` / `System.getProperty()` in Phase 1.

---

## 1. Phase 0 Build Contract

### 1.1 Repository modules

```text
pom.xml                 (aggregator + parent; imports lithe-bom; pluginManagement/config)
lithe-bom/pom.xml        (standalone BOM, no parent; dependencyManagement + version properties)
lithe-common/            (minimal real module: LitheException, HttpMethod, obvious shared types)
```

Phase 0 does not create any other Maven module.

### 1.2 Build constraints

- JDK 21 toolchain, `maven-compiler-plugin` release 21, UTF-8 source/report encoding.
- `maven-enforcer-plugin`: require Java 21, require Maven 3.9+, dependency convergence, banned dependency rules (at least: no Spring, no external HTTP runtime, no Jackson outside `lithe-json-jackson`).
- `maven-surefire-plugin` runs JUnit 5 tests of `lithe-common`.
- ArchUnit is configured and executed in Phase 0 on the base package rules that are meaningful for the existing modules; module-boundary rules are added incrementally in Phase 1.
- Code formatting plugin (Spotless + Google Java Format or equivalent) bound to verify.
- CI runs `mvn clean verify`.
- `lithe-bom` manages JUnit 5, ArchUnit, Jackson, JUnit/plugin versions used by Phase 0/1; child modules never declare versions.

### 1.3 Phase 0 acceptance API

No public API beyond the `lithe-common` types below. Phase 0 verifies:
- BOM import works for `lithe-common`;
- Java/Maven enforcement rejects invalid setup;
- architecture test infrastructure runs;
- no dependency cycles.

---

## 2. lithe-common (`io.lithe.common`)

### 2.1 `HttpMethod`

```java
public enum HttpMethod {
    GET, POST, PUT, PATCH, DELETE, OPTIONS, HEAD;

    public String value();                       // "GET", ...
    public static Optional<HttpMethod> tryParse(String token); // exact uppercase token only
}
```

- Thread-safe (enum). `tryParse` returns empty for null/unknown/lowercase tokens; Phase 1 routes only these seven methods.

### 2.2 `LitheException`

```java
public class LitheException extends RuntimeException {
    public LitheException(String message);
    public LitheException(String message, Throwable cause);
}
```

- Base of all framework exceptions. `message` non-null. Subclasses in each module define a `Reason` enum.

### 2.3 `LitheErrorCode`

```java
public enum LitheErrorCode {
    BAD_REQUEST, NOT_FOUND, METHOD_NOT_ALLOWED, PAYLOAD_TOO_LARGE, INTERNAL_ERROR;

    public String code(); // enum name
}
```

Used by Web default error responses. Phase 1 mapping: `BAD_REQUEST` 400, `NOT_FOUND` 404, `METHOD_NOT_ALLOWED` 405, `PAYLOAD_TOO_LARGE` 413, `INTERNAL_ERROR` 500.

---

## 3. lithe-router (`io.lithe.router`)

### 3.1 `RouteDefinition`

```java
public final class RouteDefinition {
    public RouteDefinition(HttpMethod method, String pattern, String routeId);
    public HttpMethod method();
    public String pattern();
    public String routeId();
}
```

- Immutable, value semantics. All accessors non-null; `routeId` non-empty.
- Pattern syntax is validated by `RouteTableBuilder.build()`, not in the constructor.
- Pattern rules: starts with `/`; no empty segment (no `//`); variables are `{name}` with identifier `[A-Za-z_][A-Za-z0-9_]*`; variable names unique within a pattern; no wildcard; static text matched raw; no dot-segment normalization.

### 3.2 `RouteTableBuilder`

```java
public final class RouteTableBuilder {
    public RouteTableBuilder();
    public RouteTableBuilder add(RouteDefinition definition) throws LitheRouterException; // validates non-null; records definition
    public int routeCount();
    public Router build() throws LitheRouterException;
}
```

- Not thread-safe; single-builder-thread use.
- `build()` validates all patterns, duplicate `routeId`, and same-method structural conflicts (e.g. same method and same static/variable shape with different variable names). Throws `LitheRouterException` with `Reason` `INVALID_PATTERN` / `DUPLICATE_ROUTE_ID` / `ROUTE_CONFLICT`.
- `build()` freezes the table and returns an immutable `Router`. After `build()`, calling `add()` or `build()` again on the same builder throws `IllegalStateException`.
- Different HTTP methods may share the same path shape.

### 3.3 `Router`

```java
public interface Router {
    MatchResult match(HttpMethod method, String rawPath) throws LitheRouterException;
    int routeCount();
}
```

- Thread-safe, immutable, lock-free reads.
- Arguments non-null. `rawPath` must be the raw path without query/fragment, starting with `/`.
- Order: raw path syntax/encoding validation (400 semantics) → path match → method match.
- Invalid path (does not start with `/`, empty/non-valid segments per pattern rules, invalid percent encoding, invalid UTF-8 escape, encoded slash `%2F`/`%2f`, null byte, control characters) throws `LitheRouterException` with `Reason.INVALID_PATH`, regardless of whether any route exists.
- Path validation and matching never normalize `.` / `..`, never collapse `//`, never decode twice.
- Priority is a total order: compare segments left-to-right; at the first differing segment static beats dynamic. Result is independent of registration order.
- HEAD matching: explicit HEAD route wins; otherwise HEAD matches GET route as `MATCHED` with the GET routeId.
- OPTIONS matching: explicit OPTIONS route wins; otherwise if the path exists but has no OPTIONS route, return `METHOD_NOT_ALLOWED` with complete Allow set; Web generates automatic 204 OPTIONS. If path does not exist, return `NOT_FOUND`.

### 3.4 `MatchResult`

```java
public final class MatchResult {
    public enum Kind { MATCHED, METHOD_NOT_ALLOWED, NOT_FOUND }

    public Kind kind();
    public String routeId();                       // nullable; non-null only for MATCHED
    public PathParams pathParams();                // non-null; empty unless MATCHED
    public Set<HttpMethod> allowedMethods();       // non-null immutable; empty unless METHOD_NOT_ALLOWED
}
```

- Immutable.
- `allowedMethods()` for `METHOD_NOT_ALLOWED` is the complete Allow set: registered methods for the shape plus implicit `HEAD` when `GET` exists, plus `OPTIONS`.

### 3.5 `PathParams`

```java
public interface PathParams {
    int size();
    String nameAt(int index);
    String valueAt(int index);
    String get(String name);   // nullable when absent
}
```

- Immutable, thread-safe; values are UTF-8 percent-decoded exactly once.
- No `Map` allocation is required by the contract.

### 3.6 `LitheRouterException`

```java
public class LitheRouterException extends LitheException {
    public enum Reason { INVALID_PATTERN, ROUTE_CONFLICT, DUPLICATE_ROUTE_ID, INVALID_PATH }
    public Reason reason();
    public LitheRouterException(Reason reason, String message);
    public LitheRouterException(Reason reason, String message, Throwable cause);
}
```

- `INVALID_PATH` reachable only from `Router.match`; Web maps it to HTTP 400.

---

## 4. lithe-http-api (`io.lithe.http`)

### 4.1 `HttpHandler`

```java
@FunctionalInterface
public interface HttpHandler {
    void handle(HttpRequest request, HttpResponse response) throws Exception;
}
```

- Called by the Runtime Adapter on a per-request execution thread (virtual thread in JDK adapter).
- May be invoked concurrently. `request`/`response` must not be retained after return.
- If the handler throws, Adapter must not write a second response; if uncommitted, Adapter aborts the exchange; if committed, Adapter aborts the connection.

### 4.2 `HttpServerConfig`

```java
public final class HttpServerConfig {
    public static Builder builder();
    public String host();               // default "0.0.0.0"
    public int port();                  // default 8080; valid 0..65535; 0 = ephemeral
    public long maxRequestBodySize();   // default 1 MiB; must be > 0
    public Duration shutdownTimeout();  // default 30s; must be > 0

    public static final class Builder {
        public Builder host(String host);
        public Builder port(int port);
        public Builder maxRequestBodySize(long bytes);
        public Builder shutdownTimeout(Duration timeout);
        public HttpServerConfig build(); // throws IllegalArgumentException naming invalid field
    }
}
```

- Immutable, thread-safe. No environment/system-property/file configuration is read.

### 4.3 `HttpServerProvider`

```java
public interface HttpServerProvider {
    HttpServer create(HttpServerConfig config, HttpHandler handler) throws LitheHttpException;
}
```

- Stateless/reusable, thread-safe. No ServiceLoader discovery; provider is explicitly supplied by Starter/application.
- Arguments non-null. Resource initialization failure throws `LitheHttpException` (`Reason.START_FAILED`).

### 4.4 `HttpServer`

```java
public interface HttpServer {
    void start() throws LitheHttpException;
    int port();                               // actual bound port; valid after start
    HttpServerState state();
    void stopAccepting();
    boolean awaitDrained(Duration timeout);   // true if fully drained
    void close();                             // idempotent; closes runtime + adapter executor
    void abort();                             // idempotent; force terminates connections
}
```

- `HttpServerState`: `NEW, RUNNING, STOPPING, STOPPED, FAILED`.
- `start()`: NEW → RUNNING synchronously; binds/listens, begins accepting; supports port 0; failure → FAILED and throws `LitheHttpException(START_FAILED)`; calling start in any other state throws `IllegalStateException`.
- `port()`: returns actual bound port after successful start; before start throws `IllegalStateException`.
- `stopAccepting()`: stops accepting new connections/requests; RUNNING → STOPPING. Idempotent once STOPPING/STOPPED; in NEW/FAILED no-op. Must not terminate already in-flight requests.
- `awaitDrained(timeout)`: blocks until all in-flight requests finish or timeout elapses; returns true if drained, false on timeout. `timeout` non-null and non-negative. Thread-safe for multiple callers; callable after `stopAccepting()`; in NEW returns true, in STOPPED returns true.
- `close()`: callable in any state; idempotent; thread-safe. Stops accepting if needed, aborts any remaining in-flight requests, shuts down adapter-owned executor, releases all resources, sets STOPPED. Blocks until resources released. Does not throw checked exceptions; does not expose executor types.
- `abort()`: callable in any state; idempotent; immediately terminates active requests/connections and releases runtime resources; sets STOPPED. Subsequent `close()` is a no-op.
- Adapter owns its threads/executor; Core never sees or closes them.

### 4.5 `HttpRequest`

```java
public interface HttpRequest {
    HttpMethod method();
    String rawTarget();          // exact request-target from request line
    String rawPath();            // raw path, undecoded, no query
    String rawQuery();           // nullable; raw query without '?'
    Headers headers();           // immutable multi-value headers
    long contentLength();        // -1 when unknown
    InputStream body();          // one-shot; non-null; throws LitheHttpException(PAYLOAD_TOO_LARGE)
    String remoteAddress();      // nullable when unavailable
}
```

- Valid only during the handler invocation; not thread-safe.
- `body()` first call returns input stream capped at `maxRequestBodySize`; exceeding limit throws `LitheHttpException(Reason.PAYLOAD_TOO_LARGE)`; second call throws `IllegalStateException`.
- Oversized body handling: Starter passes the configured `maxRequestBodySize` to both Adapter and Web. Web checks `request.contentLength() > maxRequestBodySize` before invoking the route handler and returns the default JSON 413; unknown/chunked bodies exceeding the limit when read throw `LitheHttpException(Reason.PAYLOAD_TOO_LARGE)`, mapped by Web to 413. If Web has already committed a response, Adapter closes the connection.
- Raw path/query not decoded by adapter; JDK adapter uses `getRequestURI().getRawPath()` / `getRawQuery()`.

### 4.6 `HttpResponse`

```java
public interface HttpResponse {
    void setStatus(int statusCode);       // 100..599; IllegalStateException if committed
    int status();                         // default 200
    void setHeader(String name, String value); // replaces; IllegalStateException if committed
    void addHeader(String name, String value); // appends; IllegalStateException if committed
    void write(byte[] data);              // commits headers on first write; appends on subsequent writes; IllegalStateException after abort
    void commit();                        // commits headers with no body; IllegalStateException if already committed
    boolean isCommitted();
    void abort();                         // immediately aborts connection; idempotent
}
```

- Per-request object, not thread-safe.
- Header name/value validation: CR/LF or invalid chars throw `IllegalArgumentException`; header names case-insensitive.
- Automatic defaults if not set before commit: `Content-Type` may be set by Web; Adapter sets `Content-Length` when total bytes known (single `write`/small body) or uses chunked encoding; HEAD and 204/304 never send a body.
- After committed: setStatus/setHeader/addHeader throw `IllegalStateException`; `write` after abort throws `IllegalStateException`; `abort` may be called at any time and is idempotent.
- `commit()` called when already committed throws `IllegalStateException`; `write` implicitly commits.

### 4.7 `Headers`, `Header`

```java
public final class Header {
    public Header(String name, java.util.List<String> values);
    public String name();
    public java.util.List<String> values(); // immutable, order preserved
}

public interface Headers {
    java.util.List<String> get(String name); // immutable; empty if absent; case-insensitive
    String first(String name);               // nullable; first value
    boolean contains(String name);
    java.util.List<Header> all();            // immutable, order preserved
}
```

- Header names matched case-insensitively; value order preserved per name.
- Immutable.

### 4.8 `LitheHttpException`

```java
public class LitheHttpException extends LitheException {
    public enum Reason { START_FAILED, PAYLOAD_TOO_LARGE, BODY_READ_FAILED, CONNECTION_ABORTED, INVALID_RESPONSE_STATE }
    public Reason reason();
    public LitheHttpException(Reason reason, String message);
    public LitheHttpException(Reason reason, String message, Throwable cause);
}
```

---

## 5. lithe-json (`io.lithe.json`) and lithe-json-jackson (`io.lithe.json.jackson`)

### 5.1 `TypeRef<T>`

```java
public abstract class TypeRef<T> {
    protected TypeRef();                 // captures generic superclass type argument
    public java.lang.reflect.Type type();
    public static <T> TypeRef<T> of(Class<T> type);
}
```

- Immutable, thread-safe.

### 5.2 `JsonConfig`

```java
public final class JsonConfig {
    public static Builder builder();
    public long maxInputSize(); // default 1 MiB; > 0
    public static final class Builder {
        public Builder maxInputSize(long bytes);
        public JsonConfig build(); // IllegalArgumentException on invalid
    }
}
```

### 5.3 `JsonCodec`

```java
public interface JsonCodec {
    byte[] encode(Object value) throws LitheJsonException;
    <T> T decode(byte[] data, java.lang.reflect.Type type) throws LitheJsonException;
    default <T> T decode(byte[] data, TypeRef<T> type) throws LitheJsonException;
}
```

- Thread-safe; reusable.
- `encode`: UTF-8 JSON bytes; `null` allowed (encodes as `null`); failures throw `LitheJsonException(Reason.ENCODE_FAILED)`.
- `decode`: input non-null; input larger than configured `maxInputSize` throws `INPUT_TOO_LARGE`; malformed JSON throws `MALFORMED_JSON`; type conversion failure throws `TYPE_MISMATCH`; unsupported type throws `UNSUPPORTED_TYPE`; null/empty input is malformed.
- Must support records, POJOs (Jackson), generic `List<T>`, `Map<String,T>`, primitives/wrappers, enums, String, BigDecimal, java.time types supported by adapter config; implementation details isolated behind SPI.
- No Jackson types in public API.

### 5.4 `LitheJsonException`

```java
public class LitheJsonException extends LitheException {
    public enum Reason { MALFORMED_JSON, TYPE_MISMATCH, UNSUPPORTED_TYPE, INPUT_TOO_LARGE, ENCODE_FAILED }
    public Reason reason();
    public LitheJsonException(Reason reason, String message);
    public LitheJsonException(Reason reason, String message, Throwable cause);
}
```

### 5.5 Jackson adapter

- `io.lithe.json.jackson.JacksonJsonCodec implements JsonCodec`, constructor `public JacksonJsonCodec(JsonConfig config)`.
- Public class must not expose Jackson types in constructors/methods; shared immutable config; thread-safe.

---

## 6. lithe-web (`io.lithe.web`)

### 6.1 `RequestContext`

```java
public interface RequestContext {
    HttpMethod method();
    String path();                          // raw path (no query)
    PathParams pathParams();                // non-null
    String pathParam(String name);          // nullable
    String queryParam(String name);         // nullable; first value
    java.util.List<String> queryParams(String name); // immutable, empty if absent
    String header(String name);             // nullable; first value, case-insensitive
    java.util.List<String> headers(String name);
    long contentLength();                   // -1 unknown
    byte[] body();                          // one-shot; IllegalStateException on second call
    <T> T jsonBody(java.lang.reflect.Type type) throws LitheJsonException; // reads body once + decodes
    default <T> T jsonBody(TypeRef<T> type) throws LitheJsonException;
    String remoteAddress();                 // nullable
}
```

- Valid only inside current handler/middleware chain; not thread-safe.
- Query parsing (Phase 1): split on `&`, decode one time UTF-8, `+` means space; duplicate keys preserved in order; invalid percent/UTF-8 in query throws `LitheWebException(Reason.INVALID_QUERY)` mapped to 400. Empty query string has no params.
- Body over limit throws `LitheHttpException(PAYLOAD_TOO_LARGE)` mapped to 413.

### 6.2 `ResponseContext`

```java
public interface ResponseContext {
    void status(int status);                // 100..599; IllegalStateException if committed
    int status();                           // default 200
    void header(String name, String value); // replace; IllegalStateException if committed
    void addHeader(String name, String value);
    void text(String text);                 // UTF-8; default Content-Type text/plain; charset=UTF-8; commits
    void json(Object value) throws LitheJsonException;      // default Content-Type application/json; commits
    void json(int status, Object value) throws LitheJsonException;
    void bytes(byte[] data);                // commits
    StreamingResponse stream(String contentType); // chunked streaming; contentType may be null
    default StreamingResponse stream();     // equivalent to stream(null)
    boolean isCommitted();
    void abort();                           // abort underlying connection
}

public interface StreamingResponse extends AutoCloseable {
    StreamingResponse bytes(byte[] data);
    default StreamingResponse text(String text);            // UTF-8
    StreamingResponse text(String text, Charset charset);
    StreamingResponse json(Object value) throws LitheJsonException;
    StreamingResponse flush();
    @Override void close();                                 // finish stream; idempotent
}
```

- Per-request, not thread-safe; default status 200; first body write commits; after commit status/header mutation throws `IllegalStateException`.
- `stream(contentType)` commits headers immediately and switches the adapter into chunked mode; set status/headers before starting. `text`/`json`/`bytes` write one chunk each; `close()` writes the terminal chunk.
- The JDK adapter implements chunked transfer via `HttpExchange.sendResponseHeaders(status, 0)`; aborts and client disconnects close the stream and exchange so in-flight request draining works.
- Adapters without streaming support may use the default `ResponseContext.stream` fallback that buffers chunks and writes them on close.
- Setting status/header before first body write is allowed; defaults applied only when not already set.

### 6.3 `Handler`

```java
@FunctionalInterface
public interface Handler {
    void handle(RequestContext request, ResponseContext response) throws Exception;
}
```

- Called once per matched request. May be concurrent across requests. Exceptions propagate to Web exception handling.

### 6.4 `Middleware` and `Next`

```java
@FunctionalInterface
public interface Middleware {
    void apply(RequestContext request, ResponseContext response, Next next) throws Exception;
}

@FunctionalInterface
public interface Next {
    void run() throws Exception;
}
```

- Chain compiled at startup; execution order is registration order (outermost = first registered).
- Each middleware receives its own `Next`; calling the same `Next` more than once throws `LitheWebException(Reason.NEXT_ALREADY_CALLED)` (mapped to 500 if uncommitted).
- Middleware may terminate early by not calling `next.run()`; exceptions propagate outward to exception handling.

### 6.5 `ExceptionHandler`

```java
@FunctionalInterface
public interface ExceptionHandler {
    void handle(Throwable exception, RequestContext request, ResponseContext response) throws Exception;
}
```

- Registered per exception type; resolution: most specific exception type wins; same specificity resolved by registration order. Handler exceptions fall back to framework default error handling.
- Default mapping and JSON body `{"status": int, "code": string, "message": string}`; mapping per README §9.5/§25. No stack traces to clients.

### 6.6 `LitheWebException`

```java
public class LitheWebException extends LitheException {
    public enum Reason {
        NEXT_ALREADY_CALLED,
        RESPONSE_COMMITTED,
        ROUTE_HANDLER_MISMATCH,
        INVALID_QUERY,
        INVALID_BODY,
        INVALID_RESPONSE_STATE,
        SERIALIZATION_FAILED
    }
    public Reason reason();
    ...
}
```

### 6.7 `WebApplication` (HTTP bridge implementation)

```java
public final class WebApplication implements HttpHandler {
    public static Builder builder();
    public static final class Builder {
        public Builder router(Router router);
        public Builder handler(String routeId, Handler handler);
        public Builder middleware(Middleware middleware);
        public Builder exceptionHandler(Class<? extends Throwable> type, ExceptionHandler handler);
        public Builder jsonCodec(JsonCodec codec);
        public Builder maxRequestBodySize(long maxRequestBodySize);
        public WebApplication build();
    }
}
```

- Immutable after build; thread-safe; invoked concurrently by the HTTP adapter.
- Implements routing-to-handler binding, compiled middleware chain, centralized exception resolution, default error responses, automatic OPTIONS and HEAD fallback semantics.

---

## 7. lithe-http-jdk (`io.lithe.http.jdk`)

- Public class `JdkHttpServerProvider implements HttpServerProvider`, public no-arg constructor.
- Uses JDK `com.sun.net.httpserver.HttpServer` internally; no JDK HTTP types in public API.
- HTTP/1.1 plaintext; Virtual Threads per request via Adapter-owned executor; port 0 supported; enforces max request body size; preserves raw target; implements three-phase shutdown and abort.
- All JDK types (HttpExchange, URI parsing concerns) remain inside adapter.

---

## 8. lithe-core (`io.lithe.core`)

### 8.1 `ApplicationState`

```java
public enum ApplicationState { NEW, INITIALIZING, INITIALIZED, STARTING, RUNNING, STOPPING, STOPPED, FAILED }
```

Transitions: NEW → INITIALIZING → INITIALIZED → STARTING → RUNNING → STOPPING → STOPPED; any startup failure → FAILED; STOPPED cannot return to RUNNING; FAILED cannot serve requests.

### 8.2 `ApplicationComponent`

```java
public interface ApplicationComponent {
    String name();
    void initialize() throws Exception;
    void start() throws Exception;
    default void stopAccepting() throws Exception {}
    default boolean awaitDrained(Duration timeout) throws Exception { return true; }
    void close() throws Exception;
}
```

- Components registered before start. Core invokes `initialize` in registration order; then `start` in registration order; if any phase fails, state → FAILED and already-initialized/started components are closed in reverse registration order.
- Shutdown: `stopAccepting` all (reverse registration order); `awaitDrained(timeout)` within shared deadline; `close` in reverse registration order; failures during cleanup are suppressed as primary exception causes, all components still attempted; timeout uses `abort` where component supports it (HTTP adapter's close handles force).
- Component methods are called by Core lifecycle thread only; component must be thread-safe if it handles concurrent requests.

### 8.3 `LifecycleParticipant`

```java
@FunctionalInterface
public interface LifecycleParticipant {
    void onStateChanged(ApplicationState from, ApplicationState to);
}
```

- Observer registered before start; notifications synchronous in registration order; listener exceptions must not corrupt state machine or prevent cleanup (logged/suppressed by Core; no logger implementation leak).

### 8.4 `ApplicationLifecycle`

```java
public interface ApplicationLifecycle {
    ApplicationState state();
    void register(ApplicationComponent component);   // only in NEW; duplicate name throws IllegalStateException
    void register(LifecycleParticipant participant); // only before start
    void start() throws LitheLifecycleException;      // blocks until RUNNING; concurrent/repeat start rejected
    void stop(Duration timeout);                     // blocks until STOPPED or force-closed; idempotent; timeout non-null > 0
    void stop();                                     // uses lifecycle instance's configured shutdown timeout
}
```

- Thread-safe state transitions; only one start/stop execution at a time.
- `start()` in RUNNING or after RUNNING throws `IllegalStateException`; startup failure rolls back resources, sets FAILED, throws `LitheLifecycleException` preserving root cause.
- `stop()` in NEW → STOPPED; in FAILED → no-op/STOPPED; repeated/concurrent stop waits for completion or returns when STOPPED.
- Public implementation class `DefaultApplicationLifecycle(Duration shutdownTimeout)` in core (no web/router/json/http-api imports); Starter passes `HttpServerConfig.shutdownTimeout()`.

### 8.5 `LitheLifecycleException`

```java
public class LitheLifecycleException extends LitheException { ... }
```

---

## 9. lithe-starter (`io.lithe.starter`)

### 9.1 `Lithe` (sole public entry)

```java
public final class Lithe {
    public static ApplicationBuilder create();
}
```

### 9.2 `ApplicationBuilder`

```java
public final class ApplicationBuilder {
    public ApplicationBuilder route(HttpMethod method, String path, Handler handler);
    public ApplicationBuilder get(String path, Handler handler);
    public ApplicationBuilder post(String path, Handler handler);
    public ApplicationBuilder put(String path, Handler handler);
    public ApplicationBuilder patch(String path, Handler handler);
    public ApplicationBuilder delete(String path, Handler handler);
    public ApplicationBuilder options(String path, Handler handler);
    public ApplicationBuilder head(String path, Handler handler);
    public ApplicationBuilder use(Middleware middleware); // registration order
    public ApplicationBuilder exceptionHandler(Class<? extends Throwable> type, ExceptionHandler handler);
    public ApplicationBuilder httpServerConfig(HttpServerConfig config);
    public ApplicationBuilder httpServerProvider(HttpServerProvider provider); // default: JdkHttpServerProvider
    public ApplicationBuilder jsonCodec(JsonCodec codec); // default: JacksonJsonCodec(default JsonConfig)
    public Application build() throws LitheRouterException;
    public Application start() throws LitheRouterException, LitheLifecycleException; // convenience: build().start()
}
```

- Builder not thread-safe; routes/middleware/exception handlers configured before build. Defaults: JDK provider, Jackson codec, default HttpServerConfig.
- `build()` freezes routes via `RouteTableBuilder.build()`, creates web binding and lifecycle; no network binding yet. Route/handler binding inconsistency throws `LitheWebException(ROUTE_HANDLER_MISMATCH)` at build.
- `Application`: `start()`, `stop()`, `stop(Duration)`, `state()`, `port()` (valid after start; before start `IllegalStateException`), `lifecycle()`? (not required public); start/stop delegate to core lifecycle, thread-safe/idempotent as above.

---

## 10. Default Error Response & Method Semantics (Phase 1, frozen)

- JSON body: `{"status":<int>,"code":"<CODE>","message":"<safe message>"}`, Content-Type `application/json`.
- 400 invalid path/query/request format; 404 no route; 405 method not allowed + `Allow`; 413 body too large; 500 unhandled/internal.
- OPTIONS auto: 204, Allow includes available methods + implicit HEAD/OPTIONS; explicit OPTIONS route wins.
- HEAD: explicit HEAD wins; otherwise GET route matched, no response body.
- After response committed: no second error response; log and abort connection if needed.
- No stack traces or internal class names in client messages.

---

## 11. Threading & Lifecycle Summary

- JDK adapter per-request execution: virtual threads; adapter owns executor and closes it in `HttpServer.close()`.
- RequestContext/ResponseContext/HttpRequest/HttpResponse/Next: single-request lifetime, non-thread-safe.
- Router, RouteDefinition, MatchResult, PathParams, HttpServerConfig, JsonConfig, JsonCodec adapter, Headers, Header, TypeRef: immutable/thread-safe.
- ApplicationLifecycle: thread-safe; start/stop serialized; idempotent stop; startup failure cleanup reverse order.
- Phase 1 has no DI container, no ServiceLoader discovery, no file/env/system-property configuration.
