package io.nova.data.orm.annotation;

import java.lang.annotation.*;

@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface GeneratedValue {
  GenerationType strategy() default GenerationType.IDENTITY;
}
