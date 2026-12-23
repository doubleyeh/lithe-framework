package io.lithe.data.orm.annotation;

import java.lang.annotation.*;

@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface GeneratedValue {
  GenerationType strategy() default GenerationType.IDENTITY;

  /**
   * Database sequence name used when {@link #strategy()} is {@link GenerationType#SEQUENCE}.
   * Defaults to {@code <table_name>_seq} when empty.
   */
  String sequenceName() default "";
}
