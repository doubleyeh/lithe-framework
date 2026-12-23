# LITHE Phase 2 — DI Public API Contract

Status: Implemented and verified.

## Module boundary

- `lithe-di` depends only on `lithe-common`.
- `lithe-core` depends on `lithe-di`; `ApplicationContext` owns lifecycle orchestration and holds the `BeanFactory`.
- `lithe-starter` assembles bean definitions into the context before startup.
- ArchUnit verifies `lithe-di` does not depend on core, web, router, http, json, starter, Jackson or Netty.

## Public types (`io.lithe.di`)

- `BeanDefinition<T>` + `Builder<T>`: bean class, exposed generic `Type`, name, qualifiers, scope, lazy, order, dependsOn, constructor selection, `BeanCreator<T>` factory, init/destroy callbacks.
- `Scope`: `SINGLETON`, `PROTOTYPE`.
- `Request-independent types`: `Provider<T>`, `TypeRef<T>`, `@Qualifier`, `BeanCreator<T>`.
- `BeanFactory`: get by class/qualifier/type/name/`TypeRef`, optional lookup, list/map collections, lazy provider, contains checks.
- `DefaultBeanFactory`: explicit registration, `initialize()`, `close()`, `state()` (`NEW, INITIALIZING, READY, STOPPING, STOPPED, FAILED`).
- `LitheBeanException` with reason enum (`INVALID_DEFINITION, DUPLICATE_BEAN, NO_SUCH_BEAN, MULTIPLE_CANDIDATES, CIRCULAR_DEPENDENCY, CREATION_FAILED, INITIALIZATION_FAILED, DESTROY_FAILED, CONTAINER_NOT_READY, CONTAINER_FAILED, CONTAINER_STOPPED`).

## Semantics

- Constructor injection preferred; single constructor auto-selected, multiple constructors require explicit selection.
- Constructor parameters support: direct type, `@Qualifier`, `Optional<T>`, `Provider<T>`, `List/Collection/Set<T>`, `Map<String,T>`.
- Collection ordering: `order` ascending, then registration order.
- Generic type matching distinguishes e.g. `Repo<User>` and `Repo<Order>`.
- `Provider<T>` is a delayed edge that breaks cycles; ordinary constructor cycles are rejected at initialization with a cycle path.
- All non-lazy singletons are created during container initialization before the HTTP runtime starts.
- Singleton creation failure sets container FAILED, destroys already created singletons in reverse creation order, and preserves the root cause.
- `getBean` fails clearly in NEW/FAILED/STOPPED states.
- `close()` destroys singletons in reverse creation order and is idempotent.

## Core and Starter integration

- `ApplicationContext extends ApplicationLifecycle`, exposes `beanFactory()` and `register(BeanDefinition<?>)`.
- `DefaultApplicationContext(Duration shutdownTimeout)` registers the bean factory component so beans are initialized before HTTP starts and destroyed before the HTTP runtime closes.
- `ApplicationBuilder.bean(BeanDefinition<?>)` / `beans(BeanDefinition<?>...)` register definitions.
- `Application.context()` exposes the context after build/start.
