# NOVA Phase 7 — AOT Compile-Time Generation API

Status: Implemented and verified (no GraalVM Native Image installation required for generation/tests).

## Modules

- `nova-aot`: runtime annotations and generated-code contracts; depends on common, DI, router, web.
- `nova-aot-processor`: `javax.annotation.processing` processor; depends on nova-aot, DI, common.

## Annotations (`io.nova.aot`)

- `@Component(name, qualifiers, scope, lazy, order, dependsOn)` — generates a `BeanDefinition`.
- `@Controller("/basePath")` — generates a bean definition and route registrar for `@Route` methods.
- `@Route(method = HttpMethod.GET, path = "/path")` — controller method route mapping.
- `@Inject` — selects a constructor when multiple constructors exist.
- `@PostConstruct` / `@PreDestroy` — no-arg lifecycle callbacks emitted into generated definition.
- Parameter bindings: `@PathParam`, `@QueryParam`, `@Header`, `@Body`; controller parameters may also be `RequestContext` / `ResponseContext`.

## Generated output

For each `@Component` / `@Controller`:
- `<Type>_NovaBeanDefinition implements AotBeanDefinitionProvider`
  - explicit name/qualifiers/scope/lazy/order/dependsOn
  - generated `BeanCreator` resolves constructor parameters directly via `BeanFactory` (class, `@Qualifier`, or generated `TypeRef` for generic injection), constructs with `new Type(args)` (no runtime constructor reflection)
  - generated init/destroy callbacks

For each bean declaring `@Transactional` (`io.nova.data.Transactional`) methods:
- `<Type>_NovaTxProxy extends <Type>` overrides each transactional method with `TransactionSupport.execute(novaTxDataAccess, TransactionDefinition, rollbackFor, noRollbackFor, () -> super.method(args))`
- `<Type>_NovaBeanDefinition` creator instantiates the proxy instead of the target, resolving `DataAccess` via `factory.getBean(DataAccess.class)` or, when `@Transactional(dataSource = "name")` is set, `factory.getBean(DataAccess.class, "name")`
- class/method-level attributes (`propagation`, `isolation`, `readOnly`, `timeoutMillis`, `rollbackFor`, `noRollbackFor`) are emitted into `TransactionDefinition`; target class must not be final, transactional methods must not be private/static/final/native

For each `@Controller` with routes:
- `<Type>_NovaRoutes implements AotRouteRegistrar`
  - generated `RouteDefinition` with deterministic route id
  - generated handler obtains controller from `BeanFactory`, binds path/query/header/body parameters, converts primitive types with `AotBindings` (invalid/missing -> `NovaWebException(INVALID_PARAMETER)` -> HTTP 400), invokes controller method; non-void return serialized with `ResponseContext.json`
  - method body parameters support generic types via generated `TypeRef`

Indexes and native metadata written at compile time:
- `META-INF/nova/aot/beans.index`
- `META-INF/nova/aot/routes.index`
- `META-INF/native-image/io.nova/nova-aot/reflect-config.json` for bean/controller and DTO types

## Runtime loading

- `AotRegistry.load()` / `load(ClassLoader)` reads generated index resources, instantiates generated providers/registrars, exposes beanDefinitions/routeRegistrars.
- Generated route registrars register into the existing `RouteTableBuilder` and handler table, preserving router conflict detection/freeze.
- `ApplicationBuilder.aot(AotRegistry)` integrates generated bean definitions and routes into the existing lifecycle, DI and Web pipeline.

## Compile-time validation

Processor reports compile errors for:
- `@Component`/`@Controller` on non-class/record, abstract or private types
- multiple constructors without `@Inject`
- private constructors or lifecycle methods
- lifecycle methods with parameters or non-void return
- invalid controller/route paths
- unannotated controller parameters and unsupported binding types
- `@Route` outside a `@Controller`
