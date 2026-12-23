package io.lithe.aot;

import io.lithe.common.HttpMethod;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Maps a class base path or a method to an HTTP route. */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface RequestMapping {
  String value() default "";

  HttpMethod method() default HttpMethod.GET;
}
