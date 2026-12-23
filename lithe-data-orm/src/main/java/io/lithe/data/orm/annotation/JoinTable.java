package io.lithe.data.orm.annotation;

import java.lang.annotation.*;

@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface JoinTable {
  String name() default "";

  String joinColumn() default "";

  String inverseJoinColumn() default "";
}
