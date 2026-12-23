package io.lithe.config;

import java.util.List;

/** Compile-time generated metadata contract for a {@link ConfigObject} record. */
public interface ConfigMetadata {

  /** Fully qualified record type name. */
  String typeName();

  /** Prefix declared on {@link ConfigObject}. */
  String prefix();

  /** Property metadata in record component declaration order. */
  List<ConfigPropertyMetadata> properties();
}
