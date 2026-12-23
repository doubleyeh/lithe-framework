package io.lithe.data;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Thread-safe registry of custom TypeHandler implementations. */
public final class TypeHandlerRegistry {

  private final Map<Class<?>, TypeHandler<?>> handlers = new ConcurrentHashMap<>();

  public <T> TypeHandlerRegistry register(Class<T> type, TypeHandler<T> handler) {
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(handler, "handler");
    handlers.put(type, handler);
    return this;
  }

  public <T> Optional<TypeHandler<T>> find(Class<T> type) {
    if (type == null) return Optional.empty();
    TypeHandler<?> handler = handlers.get(type);
    if (handler == null) return Optional.empty();
    return Optional.of(cast(handler));
  }

  @SuppressWarnings("unchecked")
  private static <T> TypeHandler<T> cast(TypeHandler<?> handler) {
    return (TypeHandler<T>) handler;
  }

  public boolean isEmpty() {
    return handlers.isEmpty();
  }
}
