package io.lithe.config;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Marks a configuration record for compile-time metadata generation. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface ConfigObject {
  /** Configuration key prefix; empty means top-level component names. */
  String prefix() default "";
}
