package io.lithe.di;

/** Explicit lazy dependency handle; calling get resolves/creates the target on demand. */
@FunctionalInterface
public interface Provider<T> {
  T get();
}
