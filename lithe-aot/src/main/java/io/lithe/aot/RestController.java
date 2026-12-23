package io.lithe.aot;

import io.lithe.di.Scope;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Marks a compile-time REST controller with an optional base path. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface RestController {
  /** Optional base path; may also be supplied by a class-level {@link RequestMapping}. */
  String value() default "";

  String name() default "";

  String[] qualifiers() default {};

  Scope scope() default Scope.SINGLETON;

  boolean lazy() default false;

  int order() default 0;

  String[] dependsOn() default {};
}
