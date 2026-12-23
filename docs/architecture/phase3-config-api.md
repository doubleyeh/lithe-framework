# LITHE Phase 3 — Configuration System API Contract

Status: Implemented and verified.

## Module

`lithe-config` depends only on `lithe-common`.

## Sources and precedence

Fixed priorities (higher wins), from `ConfigSourcePriority`:

1. DEFAULTS (0) — `ConfigSources.defaults(Map)`
2. FILE (100) — `ConfigSources.propertiesFile(Path)` (UTF-8 Java properties, missing file fails explicitly)
3. ENVIRONMENT (200) — `ConfigSources.environment()` / `environment(Map)`; key mapping upper-case and replace `.`/`-` with `_`
4. SYSTEM_PROPERTIES (300) — `ConfigSources.systemProperties()` / `systemProperties(Map)`
5. PROGRAMMATIC (400) — `ConfigSources.programmatic(Map)`

Custom sources use `ConfigSources.of(name, priority, Map)`. All built-in sources snapshot values at creation time.

Only `lithe-config` reads environment/system properties; other modules do not.

## Config API (`io.lithe.config.Config`)

- `get(key)`, `contains(key)`, `getRequired(key)`
- Typed access with defaults and required variants: `int`, `long`, `double`, `boolean`, `Duration`
- `getList(key, defaultValue)` for comma-separated values
- `bind(Class<T> recordType)` and `bind(recordType, prefix)`
- Config object is immutable; builder accepts `ConfigSource` instances

Conversion errors throw `LitheConfigException` with `Reason`, `key` and a message containing the key path. Values of sensitive keys (password/secret/token/credential/api-key/private-key/access-key) are masked in error messages.

## Validation and binding

- Java records only; component camelCase maps to kebab-case keys (`maxConnections` → `max-connections`).
- `@ConfigProperty(name, defaultValue, required)` overrides key/default/required.
- Nested record components bind recursively under the component prefix.
- `@Min`, `@Max` validate numeric bounds; `@NotBlank` validates strings.
- Record compact constructor failures are wrapped with the configuration path while preserving the cause.
- Supported types: String, int/long/double/boolean and wrappers, Duration, enums (case-insensitive), List<String>.

## Starter integration

- `ApplicationBuilder.config(Config)` sets the application configuration; default is an empty config (no implicit reads).
- `Application.config()` exposes it.
- Config is registered as a singleton bean named `lithe.config`, injectable as `Config` through DI.
## YAML Adapter (`lithe-config-yaml`)

- Depends on `lithe-config` and SnakeYAML (safe constructor, no arbitrary type instantiation).
- `YamlConfigSources.file(Path)` / `file(Path, priority)` / `yaml(String)` / `of(name, priority, content)`.
- Nested mappings flatten to dot-separated keys (`server.max-connections`); scalar lists flatten to comma-separated strings; multiple YAML documents are merged.
- Missing files, invalid YAML, non-mapping roots and unsafe tags fail with `LitheConfigException(SOURCE_LOAD_FAILED)`.

## Metadata Generation (`lithe-config-processor`)

- Annotation: `@ConfigObject(prefix = "...")` on a Java record.
- Compile-time annotation processor generates `<RecordName>ConfigMetadata implements ConfigMetadata` in the same package with static `INSTANCE`.
- Metadata contains type name, prefix and ordered `ConfigPropertyMetadata` entries: key, component name, type name, required, default value, min, max, notBlank.
- Mirrors record binding rules: derived kebab-case keys, `@ConfigProperty`, `@Min`, `@Max`, `@NotBlank`; explicit property names are absolute.
- Processor itself is registered via `META-INF/services/javax.annotation.processing.Processor`; non-record `@ConfigObject` types fail compilation.
- `lithe-config` and `lithe-config-yaml` remain free of processor/SnakeYAML leakage from core modules.
## Integration Example (YAML + metadata + DI + HTTP)

```java
@ConfigObject(prefix = "app")
public record AppSettings(
    @ConfigProperty(defaultValue = "hi") String greeting,
    @Min(1) int retries) {}

Config config = Config.builder()
    .addSource(ConfigSources.defaults(Map.of("app.retries", "1")))
    .addSource(YamlConfigSources.file(Path.of("application.yaml")))
    .addSource(ConfigSources.programmatic(Map.of("app.retries", "7")))
    .build();

Application app = Lithe.create()
    .config(config)
    .httpServerConfig(HttpServerConfig.builder().host("127.0.0.1").port(0).build())
    .get("/settings", (req, res) ->
        res.json(config.bind(AppSettings.class, "app")))
    .build();
```

Integration tests in `lithe-starter` verify:

- YAML file values override defaults and are overridden by programmatic configuration.
- `Config` is injectable into DI beans and bound records are returned over real HTTP.
- Annotation-processor generated `ConfigMetadata` keys match the flattened YAML keys and runtime record binding.
