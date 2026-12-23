package io.lithe.config;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Overrides a configuration record component key, default value or required flag. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.RECORD_COMPONENT)
public @interface ConfigProperty {
  String NO_DEFAULT = "\u0000NO_DEFAULT\u0000";

  /** Explicit configuration key; empty means derive from prefix and component name. */
  String name() default "";

  /** Default value used when the key is absent. */
  String defaultValue() default NO_DEFAULT;

  boolean required() default true;
}
