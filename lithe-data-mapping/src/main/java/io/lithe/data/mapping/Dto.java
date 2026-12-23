package io.lithe.data.mapping;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Marks a record or class for compile-time DTO row mapper generation. */
@Retention(RetentionPolicy.SOURCE)
@Target(ElementType.TYPE)
public @interface Dto {}
