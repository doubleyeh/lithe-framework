package io.lithe.config;

/** Immutable compile-time metadata describing one configuration record component. */
public record ConfigPropertyMetadata(
    String key,
    String componentName,
    String typeName,
    boolean required,
    String defaultValue,
    Long min,
    Long max,
    boolean notBlank) {}
