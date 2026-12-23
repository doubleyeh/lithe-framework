package io.lithe.aot;

import io.lithe.di.Scope;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Marks a class for compile-time bean definition generation. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface Component {
  String name() default "";

  String[] qualifiers() default {};

  Scope scope() default Scope.SINGLETON;

  boolean lazy() default false;

  int order() default 0;

  String[] dependsOn() default {};
}
