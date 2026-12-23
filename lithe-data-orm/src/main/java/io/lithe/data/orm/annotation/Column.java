package io.lithe.data.orm.annotation;

import java.lang.annotation.*;

@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface Column {
  String name() default "";

  boolean insertable() default true;

  boolean updatable() default true;
}
