package io.lithe.data.orm.annotation;

import java.lang.annotation.*;

@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface ManyToMany {
  String mappedBy() default "";

  FetchType fetch() default FetchType.LAZY;

  CascadeType[] cascade() default {};
}
