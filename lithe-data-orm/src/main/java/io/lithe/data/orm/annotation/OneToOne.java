package io.lithe.data.orm.annotation;

import java.lang.annotation.*;

@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface OneToOne {
  String mappedBy() default "";

  FetchType fetch() default FetchType.EAGER;

  boolean optional() default true;

  CascadeType[] cascade() default {};

  boolean orphanRemoval() default false;
}
