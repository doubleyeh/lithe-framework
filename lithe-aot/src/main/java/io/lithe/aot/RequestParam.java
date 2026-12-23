package io.lithe.aot;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Binds a method parameter to a named query parameter. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.PARAMETER)
public @interface RequestParam {
  String NO_DEFAULT = "\u0000NO_DEFAULT";

  String value() default "";

  boolean required() default true;

  String defaultValue() default NO_DEFAULT;
}
