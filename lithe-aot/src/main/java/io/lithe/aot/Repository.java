package io.lithe.aot;

import io.lithe.di.Scope;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Stereotype for a repository/data-access bean; equivalent to {@link Component}. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface Repository {
  String name() default "";

  String[] qualifiers() default {};

  Scope scope() default Scope.SINGLETON;

  boolean lazy() default false;

  int order() default 0;

  String[] dependsOn() default {};
}
