package io.nova.aot;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Binds a controller method parameter from a query parameter. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.PARAMETER)
public @interface QueryParam {

  /** Sentinel indicating no default value was configured. */
  String NO_DEFAULT = "\u0000nova-no-default";

  String value();

  /** Whether the query parameter is mandatory; defaults to true. */
  boolean required() default true;

  /** Value used when the query parameter is absent; takes precedence over required. */
  String defaultValue() default NO_DEFAULT;
}
